// Run on a synthetic APFS tree. Never call protectedStorage() or open the user's wallet.
#import "MacStorage.m"
#include <assert.h>
#include <sys/wait.h>

static NSURL *folder(NSURL *parent, NSString *name) {
    NSURL *path = [parent URLByAppendingPathComponent:name isDirectory:YES];
    assert(mkdir(path.fileSystemRepresentation, 0700) == 0);
    return path;
}

static void test(NSURL *root) {
    NSURL *src = folder(root, @"Application Support");
    NSURL *group = folder(root, @"Wallet Group");
    NSURL *tor = folder(root, @"Tor Group");
    NSURL *wallet = folder(src, @PROFILE);
    NSURL *target = [group URLByAppendingPathComponent:@PROFILE isDirectory:NO];
    NSURL *torState = folder(wallet, @"tor");
    assert([@"guard" writeToURL:[torState URLByAppendingPathComponent:@"state"] atomically:YES
                        encoding:NSUTF8StringEncoding error:nil]);
    NSArray *files = @[@"keys", @"database", @"database-wal", @"database-shm", @"настройки"];
    for (NSString *name in files)
        assert([name writeToURL:[wallet URLByAppendingPathComponent:name] atomically:YES
                    encoding:NSUTF8StringEncoding error:nil]);
    // Never merge or overwrite a second profile.
    folder(group, @PROFILE);
    assert(!migrate(src, group, tor));
    assert(!rmdir(target.fileSystemRepresentation));
    NSURL *alias = [wallet URLByAppendingPathComponent:@"alias"];
    assert(!symlink("/private/tmp", alias.fileSystemRepresentation));
    assert(!migrate(src, group, tor));
    assert(!unlink(alias.fileSystemRepresentation));
    assert(!link([wallet URLByAppendingPathComponent:@"keys"].fileSystemRepresentation, alias.fileSystemRepresentation));
    assert(!migrate(src, group, tor));
    assert(!unlink(alias.fileSystemRepresentation));
    // Match an existing Java FileChannel lock from a different process.
    int fd = open([wallet URLByAppendingPathComponent:@".instance.lock"].fileSystemRepresentation, O_WRONLY);
    assert(fd >= 0);
    struct flock claim = { .l_type = F_WRLCK, .l_whence = SEEK_SET };
    assert(!fcntl(fd, F_SETLK, &claim));
    pid_t pid = fork();
    assert(pid >= 0);
    if (!pid) _exit(migrate(src, group, tor) ? 1 : 0);
    int status;
    assert(waitpid(pid, &status, 0) == pid && WIFEXITED(status) && WEXITSTATUS(status) == 0);
    close(fd);
    struct stat before, after;
    assert(!lstat(wallet.fileSystemRepresentation, &before) && S_ISDIR(before.st_mode));
    // Simulate interruption just before the swap.
    assert(!symlink(target.fileSystemRepresentation, target.fileSystemRepresentation));
    assert(migrate(src, group, tor));
    assert(migrate(src, group, tor));
    assert(!lstat(target.fileSystemRepresentation, &after) && before.st_ino == after.st_ino);
    assert(!lstat(wallet.fileSystemRepresentation, &after) && S_ISLNK(after.st_mode));
    for (NSString *name in files)
        assert([name isEqual:[NSString stringWithContentsOfURL:[target URLByAppendingPathComponent:name]
                                    encoding:NSUTF8StringEncoding error:nil]]);
    assert([@"guard" isEqual:[NSString stringWithContentsOfURL:[tor URLByAppendingPathComponent:@"tor/state"]
                                      encoding:NSUTF8StringEncoding error:nil]]);
    // Restore with a missing compatibility link. Missing protected storage must instead fail closed.
    assert(!unlink(wallet.fileSystemRepresentation));
    assert(migrate(src, group, tor));
    assert(!rename(target.fileSystemRepresentation, [group URLByAppendingPathComponent:@"saved"].fileSystemRepresentation));
    assert(!migrate(src, group, tor));
    NSURL *empty = folder(root, @"fresh");
    assert(migrate(empty, group, tor));
    assert(migrate(empty, group, tor));
}

int main(void) {
    @autoreleasepool {
        char dir[] = "/private/tmp/pcash-test.XXXXXXXX";
        assert(mkdtemp(dir));
        NSURL *root = [NSURL fileURLWithPath:@(dir) isDirectory:YES];
        test(root);
        assert([NSFileManager.defaultManager removeItemAtURL:root error:nil]);
        puts("macOS migration tests passed");
    }
}
