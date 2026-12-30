# Stage and publish the selected release directory as a unit.
outputs="$repo/desktopApp/build/outputs"
release="$outputs/desktop"
files=(
    macos-arm64/p.cash-apple-arm64.zip
    linux-x64/p.cash-linux-x64.deb
    windows-x64/p.cash-windows-x64.msi
)

select_release() {
    local description=$1 usage="Usage: tools/${0##*/} [--apple | --linux | --windows]"
    shift
    subdir=
    if [[ $# == 0 ]]; then return 0; fi
    [[ $# == 1 ]] || { echo "$usage" >&2; exit 2; }
    case "$1" in
        --apple)   files=("${files[0]}") ;;
        --linux)   files=("${files[1]}") ;;
        --windows) files=("${files[2]}") ;;
        --help)
            echo "$usage"
            echo "$description"
            echo "Select one platform or omit the option for all three."
            exit 0
            ;;
        *) echo "$usage" >&2; exit 2 ;;
    esac
    # Replace only this platform's directory, including any old signatures.
    subdir="/${files[0]%/*}"
}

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
        destination="$release$subdir"
        cleanup() {
            if [[ -d $scratch/previous && ! -e $destination ]]; then mv "$scratch/previous" "$destination"; fi
            rm -rf "$scratch"
        }
        trap cleanup EXIT
        trap 'exit 130' INT
        trap 'exit 143' TERM
        for path in "${files[@]}"; do mkdir -p "$pending/${path%/*}"; done
        "$@"
        mkdir -p "${destination%/*}"
        if [[ -e $destination ]]; then mv "$destination" "$scratch/previous"; fi
        mv "$pending$subdir" "$destination"
        for path in "${files[@]}"; do echo "$release/$path"; done
    ) 9>&-
)

# Both build and PGP signing verify the actual contents of the final distribution.
verify_apple_zip() {
    local archive=$1 check=$2
    ditto -x -k "$archive" "$check"
    local app="$check/P.CASH.app"
    codesign --verify --deep --strict --verbose=2 "$app"
    xcrun stapler validate "$app"
    spctl --assess --type execute --verbose=4 "$app"
}
