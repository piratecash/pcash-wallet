#!/usr/bin/env bash
set -euo pipefail

tools_dir=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$tools_dir/.." && pwd)
if [[ ${1:-} == --help && $# == 1 ]]; then
    echo "Usage: tools/build-desktop.sh"
    echo "Builds HEAD on an Apple Silicon Mac with JDK 21 and Docker. Sign with tools/sign-desktop.sh."
    exit 0
fi
[[ $# == 0 ]] || { echo "Usage: tools/build-desktop.sh" >&2; exit 2; }
source "$tools_dir/desktop/release-files.sh"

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

build_desktop() {
    [[ $(uname -s) == Darwin && $(uname -m) == arm64 ]] || {
        echo "The macOS ARM64 bundle requires an Apple Silicon Mac." >&2; exit 1;
    }
    export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 21)}"
    commit=$(git -C "$repo" rev-parse HEAD)
    git -C "$repo" archive -o "$scratch/source.tar" "$commit"
    mkdir "$scratch/src"
    tar -xf "$scratch/source.tar" -C "$scratch/src"
    cd "$scratch/src"
    version=$(sed -nE 's/^[[:space:]]*versionName[[:space:]]+"([^"]+)".*$/\1/p' app/build.gradle)
    if ! [[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "Expected a numeric Android versionName, found '$version'." >&2; exit 1
    fi
    echo "Building $commit with Android versionName $version"
    ./gradlew :desktopApp:createDistributable "-PdesktopPackageVersion=$version" --build-cache
    app=desktopApp/build/compose/binaries/main/app/P.CASH.app
    [[ $(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Contents/Info.plist") == "$version" ]]
    /usr/bin/ditto -c -k --sequesterRsrc --keepParent "$app" "$pending/${files[0]}"
    cd "$repo"
    build_in_docker "${files[1]}" linux
    build_in_docker "${files[2]}" windows
}

with_release_lock build_desktop
