#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/stat.h>
#include <unistd.h>
#include <sys/syscall.h>

// Android's Java creationTime() may substitute mtime. Only report a confirmed birth time.
JNIEXPORT jlong JNICALL
Java_com_pvzhe_hybrid_PackagedPayload_birthTimeMillis(JNIEnv* env, jclass cls, jbyteArray path) {
    (void)cls;
    // The libc wrapper is optional on older Android versions.
    int (*get_statx)(int, const char*, int, unsigned, struct statx*) = dlsym(RTLD_DEFAULT, "statx");
    if (!get_statx) return 0;
    jbyte* name = (*env)->GetByteArrayElements(env, path, NULL);
    if (!name) return 0;
    struct statx info = {0};
    int result = get_statx(AT_FDCWD, (const char*)name, AT_SYMLINK_NOFOLLOW, STATX_BTIME, &info);
    (*env)->ReleaseByteArrayElements(env, path, name, JNI_ABORT);
    if (result || !(info.stx_mask & STATX_BTIME)) return 0;
    return info.stx_btime.tv_sec * 1000 + info.stx_btime.tv_nsec / 1000000;
}

JNIEXPORT jint JNICALL
Java_com_pvzhe_hybrid_PackagedPayload_renameAtomic(JNIEnv* env, jclass cls,
                                                   jbyteArray from, jbyteArray to, jboolean exchange) {
    (void)cls;
    jbyte* source = (*env)->GetByteArrayElements(env, from, NULL);
    if (!source) return ENOMEM;
    jbyte* target = (*env)->GetByteArrayElements(env, to, NULL);
    int error = ENOMEM;
    if (target) {
        // RENAME_EXCHANGE swaps complete trees. RENAME_NOREPLACE publishes a new path.
        unsigned flags = exchange ? 2u : 1u;
        error = syscall(__NR_renameat2, AT_FDCWD, source, AT_FDCWD, target, flags) == 0 ? 0 : errno;
        (*env)->ReleaseByteArrayElements(env, to, target, JNI_ABORT);
    }
    (*env)->ReleaseByteArrayElements(env, from, source, JNI_ABORT);
    return error;
}
