// Starts a program as Android starts an app's: with a system call filter and no way to gain privileges.
//
// Android ends a program that makes a call outside its list (SIGSYS) and does not let an app make hard
// links. Ordinary Linux allows both, so a runtime that works there proves little. On ARM64 this installs
// the strictest filter an app can meet: every call from 424 on, and every older one that no Android version
// lists, raises SIGSYS. On another machine, where an emulator makes the calls, only hard links are refused.
//
// It stands for the filter alone. SELinux, linker namespaces and the phone's kernel are not here.
#define _GNU_SOURCE
#include <errno.h>
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <stdio.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <unistd.h>

#define LENGTH(a) (sizeof(a) / sizeof((a)[0]))

#if defined(__aarch64__)
#define ARCH AUDIT_ARCH_AARCH64
static const unsigned int linked[] = { SYS_linkat };
static const unsigned int refused[] = {
    18, 39, 40, 41, 42, 51, 58, 89,            // lookup_dcookie umount2 mount pivot_root nfsservctl chroot vhangup acct
    99,                                        // set_robust_list
    104, 105, 106, 112, 116, 142,              // kexec_load init_module delete_module clock_settime syslog reboot
    143, 144, 145, 146, 147, 149, 151, 152,    // setregid setgid setreuid setuid setresuid setresgid setfsuid setfsgid
    159, 161, 162, 170, 171,                   // setgroups sethostname setdomainname settimeofday adjtimex
    180, 181, 182, 183, 184, 185,              // mq_*
    186, 187, 188, 189, 190, 191, 192, 193,    // msg* sem*
    194, 195, 196, 197, 202,                   // shm* accept
    217, 218, 219, 224, 225,                   // add_key request_key keyctl swapon swapoff
    234, 235, 236, 237, 238, 239,              // remap_file_pages mbind get_mempolicy set_mempolicy migrate_pages move_pages
    262, 263, 264, 265, 266, 272, 273,         // fanotify_init fanotify_mark name_to_handle_at open_by_handle_at clock_adjtime kcmp finit_module
    288, 289, 290, 292, 293, 294,              // pkey_* io_pgetevents rseq kexec_file_load
};
#define NEWER_THAN_ANDROID 424u
#elif defined(__x86_64__)
#define ARCH AUDIT_ARCH_X86_64
static const unsigned int linked[] = { SYS_link, SYS_linkat };
static const unsigned int refused[] = { 0xffffu };
#define NEWER_THAN_ANDROID 0xffffu
#else
#error "ARM64, or x86-64 under an emulator"
#endif

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: app-filter PROGRAM [ARGUMENT...]\n");
        return 125;
    }
    struct sock_filter code[8 + 2 * (LENGTH(linked) + LENGTH(refused))];
    unsigned short n = 0;
    code[n++] = (struct sock_filter)BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, arch));
    code[n++] = (struct sock_filter)BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, ARCH, 1, 0);
    code[n++] = (struct sock_filter)BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP);
    code[n++] = (struct sock_filter)BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr));
    for (size_t i = 0; i < LENGTH(linked); i++) {
        code[n++] = (struct sock_filter)BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, linked[i], 0, 1);
        code[n++] = (struct sock_filter)BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ERRNO | EACCES);
    }
    for (size_t i = 0; i < LENGTH(refused); i++) {
        code[n++] = (struct sock_filter)BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, refused[i], 0, 1);
        code[n++] = (struct sock_filter)BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP);
    }
    code[n++] = (struct sock_filter)BPF_JUMP(BPF_JMP | BPF_JGE | BPF_K, NEWER_THAN_ANDROID, 0, 1);
    code[n++] = (struct sock_filter)BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_TRAP);
    code[n++] = (struct sock_filter)BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW);
    struct sock_fprog program = { n, code };
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0 || prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, &program) != 0) {
        perror("app-filter");
        return 125;
    }
    execv(argv[1], argv + 1);
    perror(argv[1]);
    return 127;
}
