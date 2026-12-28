// Compiled into the signed app. Never accept profile paths from JVM properties or argv.
#import <Foundation/Foundation.h>
#import <Security/Security.h>
#include <jni.h>
#include <fcntl.h>
#include <sys/file.h>
#include <sys/stat.h>
#include <unistd.h>

#ifndef PCASH_TEAM
#error Specify the signing team
#endif
#define BUNDLE @"cash.p.terminal"
#define PROFILE "p.cash"

static BOOL inspect(int dir, const char *name, struct stat *st) {
    if (fstatat(dir, name, st, AT_SYMLINK_NOFOLLOW) == 0) return st->st_uid == geteuid();
    if (errno != ENOENT) return NO;
    *st = (struct stat){0};
    return YES;
}

static BOOL matchesLink(int fd, const char *name, const char *expected) {
    char link[PATH_MAX];
    ssize_t n = readlinkat(fd, name, link, sizeof(link));
    return n >= 0 && (size_t)n == strlen(expected) && !memcmp(link, expected, n);
}

// Reject aliases to files outside the container, mounted subtrees and special files.
// Do not read the contents of any wallet file.
static BOOL safeTree(NSURL *url, dev_t device) {
    __block BOOL ok = YES;
    NSDirectoryEnumerator *entries = [NSFileManager.defaultManager
        enumeratorAtURL:url includingPropertiesForKeys:@[] options:0
        errorHandler:^BOOL(NSURL *unused, NSError *error) { ok = NO; return NO; }];
    if (!entries) return NO;
    for (NSURL *entry in entries) {
        struct stat st;
        if (lstat(entry.fileSystemRepresentation, &st) || st.st_uid != geteuid() || st.st_dev != device)
            return NO;
        if (!S_ISDIR(st.st_mode) && !(S_ISREG(st.st_mode) && st.st_nlink == 1)) return NO;
    }
    return ok;
}

static int openDirectory(NSURL *url) {
    return open(url.fileSystemRepresentation, O_RDONLY | O_DIRECTORY | O_NOFOLLOW_ANY | O_CLOEXEC);
}

// APFS swaps a directory and a temporary self-link in one transaction. A crash
// leaves either the intact original or the complete protected wallet, including WALs.
static BOOL migrate(NSURL *support, NSURL *group, NSURL *torGroup) {
    NSURL *target = [group URLByAppendingPathComponent:@PROFILE isDirectory:NO];
    const char *path = target.fileSystemRepresentation;
    int src = openDirectory(support), dst = openDirectory(group), tor = openDirectory(torGroup);
    int wallet = -1, lock = -1;
    struct stat old, dest, moved, oldTor, newTor;
    BOOL ok = NO;
    if (!path || src < 0 || dst < 0 || tor < 0 || flock(dst, LOCK_EX | LOCK_NB)) goto done;
    if (!inspect(src, PROFILE, &old) || !inspect(dst, PROFILE, &dest)) goto done;
    if (S_ISDIR(old.st_mode)) {
        if (dest.st_mode && !matchesLink(dst, PROFILE, path)) goto done;
        wallet = openat(src, PROFILE, O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
        if (wallet < 0 || fstat(wallet, &moved) || moved.st_ino != old.st_ino || moved.st_dev != old.st_dev) goto done;
        // FileChannel.tryLock used by previous P.CASH versions uses POSIX record locks.
        lock = openat(wallet, ".instance.lock", O_WRONLY | O_NONBLOCK | O_CREAT | O_NOFOLLOW | O_CLOEXEC, 0600);
        struct flock claim = { .l_type = F_WRLCK, .l_whence = SEEK_SET };
        if (lock < 0 || fcntl(lock, F_SETLK, &claim)) goto done;
        if (!safeTree([support URLByAppendingPathComponent:@PROFILE isDirectory:YES], old.st_dev)) goto done;
        if (!dest.st_mode && symlinkat(path, dst, PROFILE)) goto done;
        if (renameatx_np(src, PROFILE, dst, PROFILE, RENAME_SWAP)) goto done;
        if (!inspect(dst, PROFILE, &moved) || moved.st_ino != old.st_ino || moved.st_dev != old.st_dev) goto done;
    } else {
        if (old.st_mode) {
            // A dangling migrated link must never turn into a new empty wallet.
            if (!matchesLink(src, PROFILE, path) || !S_ISDIR(dest.st_mode)) goto done;
        } else {
            if (dest.st_mode ? !S_ISDIR(dest.st_mode) : mkdirat(dst, PROFILE, 0700) != 0) goto done;
            if (symlinkat(path, src, PROFILE)) goto done;
        }
        wallet = openat(dst, PROFILE, O_DIRECTORY | O_NOFOLLOW | O_CLOEXEC);
    }
    if (wallet < 0 || fchmod(wallet, 0700)) goto done;
    // Tor has its own entitlement. Resume the second move after an interrupted first start.
    if (!inspect(wallet, "tor", &oldTor) || !inspect(tor, "tor", &newTor)) goto done;
    if (oldTor.st_mode) {
        if (!S_ISDIR(oldTor.st_mode) || newTor.st_mode || renameatx_np(wallet, "tor", tor, "tor", RENAME_EXCL)) goto done;
    } else if (newTor.st_mode && !S_ISDIR(newTor.st_mode)) goto done;
    ok = faccessat(wallet, ".", R_OK | W_OK | X_OK, 0) == 0 && faccessat(tor, ".", R_OK | W_OK | X_OK, 0) == 0;
done:
    if (lock >= 0) close(lock);
    if (wallet >= 0) close(wallet);
    if (tor >= 0) close(tor);
    if (dst >= 0) close(dst);
    if (src >= 0) close(src);
    return ok;
}

static NSArray<NSString *> *protectedStorage(void) {
    if (@available(macOS 15, *)) {
        NSString *team = @PCASH_TEAM;
        NSString *group = [NSString stringWithFormat:@"%@.%@", team, BUNDLE];
        NSString *tor = [group stringByAppendingString:@".tor"];
        SecCodeRef selfCode = NULL;
        CFDictionaryRef data = NULL;
        if (SecCodeCopySelf(kSecCSDefaultFlags, &selfCode) != errSecSuccess) return nil;
        OSStatus status = SecCodeCheckValidity(selfCode, kSecCSDefaultFlags, NULL);
        if (!status) status = SecCodeCopySigningInformation(selfCode, kSecCSSigningInformation, &data);
        CFRelease(selfCode);
        if (status || !data) return nil;
        NSDictionary *signing = CFBridgingRelease(data);
        NSDictionary *rights = signing[(__bridge NSString *)kSecCodeInfoEntitlementsDict];
        if (![team isEqual:signing[(__bridge NSString *)kSecCodeInfoTeamIdentifier]] ||
            ![BUNDLE isEqual:signing[(__bridge NSString *)kSecCodeInfoIdentifier]] ||
            ![@[group, tor] isEqual:rights[@"com.apple.security.application-groups"]]) return nil;
        NSFileManager *fm = NSFileManager.defaultManager;
        NSURL *support = [fm URLForDirectory:NSApplicationSupportDirectory inDomain:NSUserDomainMask
                            appropriateForURL:nil create:YES error:nil];
        NSURL *root = [fm containerURLForSecurityApplicationGroupIdentifier:group];
        NSURL *torRoot = [fm containerURLForSecurityApplicationGroupIdentifier:tor];
        if (!support.isFileURL || !root.isFileURL || !torRoot.isFileURL || !migrate(support, root, torRoot))
            return nil;
        return @[[root.path stringByAppendingPathComponent:@PROFILE], [torRoot.path stringByAppendingPathComponent:@"tor"]];
    }
    return nil;
}

JNIEXPORT jobjectArray JNICALL Java_cash_p_terminal_network_MacStorage_open(JNIEnv *env, jobject instance) {
    @autoreleasepool {
        NSArray<NSString *> *paths = protectedStorage();
        if (!paths) {
            (*env)->ThrowNew(env, (*env)->FindClass(env, "java/io/IOException"), "Protected storage unavailable");
            return NULL;
        }
        jclass string = (*env)->FindClass(env, "java/lang/String");
        jobjectArray result = (*env)->NewObjectArray(env, 2, string, NULL);
        for (int i = 0; result && i < 2; i++) {
            NSString *path = paths[i];
            unichar chars[path.length];
            [path getCharacters:chars range:NSMakeRange(0, path.length)];
            jstring value = (*env)->NewString(env, chars, (jsize)path.length);
            if (!value) return NULL;
            (*env)->SetObjectArrayElement(env, result, i, value);
        }
        return result;
    }
}
