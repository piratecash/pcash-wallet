# Stage all platforms together and publish only a complete release.
outputs="$repo/desktopApp/build/outputs"
release="$outputs/desktop"
files=(
    macos-arm64/p.cash-apple-arm64.zip
    linux-x64/p.cash-linux-x64.deb
    windows-x64/p.cash-windows-x64.msi
)

with_release_lock() (
    mkdir -p "$outputs"
    exec 9>>"$outputs/.desktop-release.flock"
    if command -v lockf >/dev/null; then
        try_lock=(lockf -s -t 0)
        wait_lock=(lockf)
    else
        try_lock=(flock -n)
        wait_lock=(flock)
    fi
    if ! "${try_lock[@]}" 9; then
        echo "Waiting for the running desktop build or signing process..." >&2
        "${wait_lock[@]}" 9
    fi

    # Only the supervising shell holds fd 9. Docker and long-lived Gradle daemons
    # must not inherit the lock.
    (
        scratch=$(mktemp -d "$outputs/.desktop-build.XXXXXX")
        pending="$scratch/release"
        cleanup() {
            if [[ -d $scratch/previous && ! -e $release ]]; then mv "$scratch/previous" "$release"; fi
            rm -rf "$scratch"
        }
        trap cleanup EXIT
        trap 'exit 130' INT
        trap 'exit 143' TERM
        for path in "${files[@]}"; do mkdir -p "$pending/${path%/*}"; done
        "$@"
        if [[ -e $release ]]; then mv "$release" "$scratch/previous"; fi
        mv "$pending" "$release"
        for path in "${files[@]}"; do echo "$release/$path"; done
    ) 9>&-
)
