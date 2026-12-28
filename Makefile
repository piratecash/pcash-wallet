.PHONY: help
help:
	@echo "make test-macos-storage       Run migration tests on a temporary profile"
	@echo "make release-notarize-macos  Build the working tree, notarize with Apple and sign with GPG"

.PHONY: release-notarize-macos test-macos-storage

# The existing release scripts stage and verify each artifact before replacing it.
release-notarize-macos:
	PCASH_APPLE_WORKTREE=1 ./tools/build-desktop.sh --apple
	./tools/sign-desktop.sh --apple

test-macos-storage:
	@set -e; tmp=$$(mktemp -d /private/tmp/pcash-test.XXXXXXXX); \
	trap 'rm -rf "$$tmp"' EXIT; \
	jdk=$$(/usr/libexec/java_home -v 21); \
	xcrun clang -Wall -Werror -fobjc-arc -mmacosx-version-min=15.0 \
	    -I"$$jdk/include" -I"$$jdk/include/darwin" -DPCASH_TEAM='"TESTTEAM01"' \
	    -framework Security -framework Foundation tools/desktop/test-storage.m -o "$$tmp/test"; \
	"$$tmp/test"
