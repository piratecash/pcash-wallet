#!/usr/bin/env bash
set -euo pipefail

tools_dir=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$tools_dir/.." && pwd)
source "$tools_dir/desktop/release-files.sh"
select_release "Builds HEAD. Apple requires Apple Silicon, Xcode, JDK 21, Developer ID and a notary profile. Linux and Windows require Docker." "$@"

build_in_docker() (
    local platform=${1%/*} filename=${1##*/} context=$2
    local image="pcash-desktop-$platform:local"
    docker build --platform linux/amd64 --tag "$image" "$tools_dir/desktop/$context"
    # Docker Desktop may not share the temporary release directory with its VM.
    local container
    container=$(docker create -i --platform linux/amd64 \
        --mount type=volume,source=pcash-desktop-gradle-linux-amd64,target=/gradle \
        --volume /out \
        -e GRADLE_USER_HOME=/gradle -e "PACKAGE_VERSION=$version" \
        -e "PACKAGE_FILENAME=$filename" "$image")
    trap 'docker rm -fv "$container" >/dev/null' EXIT
    docker start -ai "$container" < "$scratch/source.tar"
    docker cp "$container:/out/$filename" "$pending/$1"
    [[ -s "$pending/$1" ]]
)

build_apple() (
    [[ $(uname -s) == Darwin && $(uname -m) == arm64 ]] || {
        echo "The macOS ARM64 bundle requires an Apple Silicon Mac." >&2; exit 1;
    }
    [[ -z ${GITHUB_ACTIONS:-} ]] || { echo "Sign Apple releases locally" >&2; exit 1; }
    export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
    local profile=${MACOS_NOTARY_PROFILE:-corsa-notary}
    local auth=(--keychain-profile "$profile")
    xcrun notarytool history "${auth[@]}" --output-format json >/dev/null
    if [[ ${PCASH_APPLE_WORKTREE:-0} == 1 ]]; then
        cd "$repo"
    else
        mkdir "$scratch/src"
        tar -xf "$scratch/source.tar" -C "$scratch/src"
        cd "$scratch/src"
    fi
    ./gradlew :desktopApp:createDistributable "-PdesktopPackageVersion=$version" -PprotectedMac=true --build-cache
    app="$scratch/P.CASH.app"
    ditto desktopApp/build/compose/binaries/main/app/P.CASH.app "$app"
    [[ $(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Contents/Info.plist") == "$version" ]]
    python3 tools/desktop/sign-macos.py "$app"

    local logs id result
    logs=$(mktemp -d "$outputs/notary-$version.XXXXXXXX")
    echo "Apple submission logs: $logs"
    ditto -c -k --sequesterRsrc --keepParent "$app" "$scratch/submission.zip"
    xcrun notarytool submit "$scratch/submission.zip" "${auth[@]}" --no-wait --output-format json > "$logs/submission.json"
    id=$(plutil -extract id raw -expect string "$logs/submission.json")
    [[ -n "$id" ]]
    echo "Waiting for Apple: $id"
    result=0
    xcrun notarytool wait "$id" "${auth[@]}" --output-format json > "$logs/result.json" || result=$?
    xcrun notarytool log "$id" "$logs/log.json" "${auth[@]}" || echo "Apple log unavailable for $id" >&2
    if [[ $result != 0 || $(plutil -extract status raw "$logs/result.json") != Accepted ]]; then
        echo "Apple has not accepted this build. Inspect $logs" >&2
        exit 1
    fi
    xcrun stapler staple "$app"
    ditto -c -k --sequesterRsrc --keepParent "$app" "$pending/$1"
    verify_apple_zip "$pending/$1" "$scratch/check"
    # Preserve the previous ZIP and its matching PGP signatures as a set.
    if [[ -d "$release/macos-arm64" ]]; then
        local backup
        backup=$(mktemp -d "$outputs/previous-macos.XXXXXXXX")
        ditto "$release/macos-arm64" "$backup"
        echo "Previous macOS release saved in $backup"
    fi
)

build_desktop() {
    local commit version path
    commit=$(git -C "$repo" rev-parse HEAD)
    if [[ ${PCASH_APPLE_WORKTREE:-0} == 1 ]]; then
        [[ "$subdir" == /macos-arm64 ]] || { echo "Worktree mode requires --apple" >&2; exit 2; }
        cp "$repo/app/build.gradle" "$scratch/version.gradle"
        echo "Building the local Apple working tree"
    else
        git -C "$repo" show "$commit:app/build.gradle" > "$scratch/version.gradle"
        echo "Building $commit"
        git -C "$repo" archive -o "$scratch/source.tar" "$commit"
    fi
    version=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]+"([^"]+)".*$/\1/p' "$scratch/version.gradle")
    if ! [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "Expected a numeric Android versionName, found '$version'." >&2; exit 1
    fi
    echo "Android versionName $version"
    for path in "${files[@]}"; do
        echo "Building ${path%/*}"
        case "${path%/*}" in
            macos-arm64) build_apple "$path" ;;
            linux-x64)   build_in_docker "$path" linux ;;
            windows-x64) build_in_docker "$path" windows ;;
            *) echo "Unsupported desktop package: $path" >&2; exit 1 ;;
        esac
    done
}

with_release_lock build_desktop
