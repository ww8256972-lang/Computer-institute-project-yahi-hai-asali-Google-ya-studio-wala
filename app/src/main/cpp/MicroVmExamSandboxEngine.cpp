#include <jni.h>
#include <sys/prctl.h>
#include <sys/resource.h>

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_waqar_institute_sandbox_MicroVmExamSandboxManager_nativeEnterMicroVmExamSandbox(
    JNIEnv* /* env */,
    jobject /* thiz */) {
    // 1. Block privilege escalation inside the exam sandbox execution thread
    const int noNewPrivsRc = prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0);
    // 2. Block memory core dumps and ptrace attachment to the exam memory space
    const int dumpableRc = prctl(PR_SET_DUMPABLE, 0, 0, 0, 0);
    const int verifiedDumpable = prctl(PR_GET_DUMPABLE, 0, 0, 0, 0);
    // 3. Enforce zero core-file size limit (RLIMIT_CORE = 0) and verify kernel applied it
    struct rlimit coreLimit{0, 0};
    const int rlimitRc = setrlimit(RLIMIT_CORE, &coreLimit);
    struct rlimit verifyLimit{1, 1};
    const int verifyLimitRc = getrlimit(RLIMIT_CORE, &verifyLimit);

    const bool coreDisabled = (rlimitRc == 0) &&
        (verifyLimitRc == 0) &&
        (verifyLimit.rlim_cur == 0) &&
        (verifyLimit.rlim_max == 0);
    const bool sandboxLocked = (noNewPrivsRc == 0) &&
        (dumpableRc == 0) &&
        (verifiedDumpable == 0) &&
        coreDisabled;

    return sandboxLocked ? JNI_TRUE : JNI_FALSE;
}
