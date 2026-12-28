#!/usr/bin/env bash
set -euo pipefail

tools_dir=$(cd "$(dirname "$0")" && pwd)
repo=$(cd "$tools_dir/.." && pwd)
key=${GPG_KEY_ID:-A6F0CB1BB25FFE99}
source "$tools_dir/desktop/release-files.sh"
select_release "Signs the desktop release packages and SHA-256 files using GPG_KEY_ID (default: $key)." "$@"

sign_desktop() {
    for path in "${files[@]}"; do
        [[ -s $release/$path ]] || {
            echo "Missing $release/$path. Run tools/build-desktop.sh${1:+ $1} first." >&2; exit 1;
        }
        ln "$release/$path" "$pending/$path"
        if [[ $path == macos-arm64/* && $(uname -s) == Darwin ]]; then
            verify_apple_zip "$pending/$path" "$scratch/check"
        fi
    done

    for path in "${files[@]}"; do
        (
            cd "$pending/${path%/*}"
            name=${path##*/}
            shasum -a 256 "$name" > "$name.sha256"
            for file in "$name" "$name.sha256"; do
                gpg --local-user "$key" --armor --detach-sign --output "$file.asc" -- "$file"
                gpg --verify "$file.asc" "$file"
            done
            shasum -a 256 -c "$name.sha256"
        )
    done
}

with_release_lock sign_desktop "$@"
