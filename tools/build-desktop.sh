#!/usr/bin/env bash
set -euo pipefail

tools_dir=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$tools_dir/.." && pwd)
source "$tools_dir/desktop/release-files.sh"
select_release "Builds HEAD. macOS requires Apple Silicon and JDK 21. Linux and Windows require Docker." "$@"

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
    export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
    mkdir "$scratch/src"
    tar -xf "$scratch/source.tar" -C "$scratch/src"
    cd "$scratch/src"
    ./gradlew :desktopApp:createDistributable "-PdesktopPackageVersion=$version" --build-cache
    app=desktopApp/build/compose/binaries/main/app/P.CASH.app
    [[ $(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Contents/Info.plist") == "$version" ]]
    /usr/bin/ditto -c -k --sequesterRsrc --keepParent "$app" "$pending/$1"
)

build_desktop() {
    local commit version path
    commit=$(git -C "$repo" rev-parse HEAD)
    version=$(git -C "$repo" show "$commit:app/build.gradle" |
        sed -nE 's/^[[:space:]]*versionName[[:space:]]+"([^"]+)".*$/\1/p')
    if ! [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "Expected a numeric Android versionName, found '$version'." >&2; exit 1
    fi
    echo "Building $commit with Android versionName $version"
    git -C "$repo" archive -o "$scratch/source.tar" "$commit"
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
