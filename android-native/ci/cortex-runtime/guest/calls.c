// What programs ask the kernel and the C library for, checked one by one. Prints one line for each.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <sched.h>
#include <semaphore.h>
#include <setjmp.h>
#include <signal.h>
#include <spawn.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/eventfd.h>
#include <sys/file.h>
#include <sys/inotify.h>
#include <sys/ipc.h>
#include <sys/mman.h>
#include <sys/resource.h>
#include <sys/shm.h>
#include <sys/signalfd.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/timerfd.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

extern char **environ;
static int bad;
static void say(const char *name, int ok) {
    printf("%s %s%s%s\n", ok ? "ok" : "FAIL", name, ok ? "" : ": ", ok ? "" : strerror(errno));
    fflush(stdout);
    bad |= !ok;
    errno = 0;
}
// A call this kernel or Android may refuse has to come back with an error, not end the program
static int answers(long result) { return result >= 0 || errno == ENOSYS || errno == EPERM || errno == EACCES || errno == EINVAL || errno == EBADF || errno == EFAULT || errno == ENOENT; }

static sigjmp_buf back;
static volatile sig_atomic_t seen;
static void jump(int s) { seen = s; siglongjmp(back, 1); }
static void count(int s) { (void)s; seen++; }

static _Thread_local int mine = 7;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t turn = PTHREAD_COND_INITIALIZER;
static long total;
static int ready;
static void *worker(void *arg) {
    mine = (int)(long)arg;
    for (int i = 0; i < 2000; i++) { pthread_mutex_lock(&lock); total++; pthread_mutex_unlock(&lock); }
    pthread_mutex_lock(&lock); ready++; pthread_cond_broadcast(&turn); while (ready < 64) pthread_cond_wait(&turn, &lock); pthread_mutex_unlock(&lock);
    return (void *)(long)(mine == (int)(long)arg);
}
static void *forever(void *arg) { (void)arg; for (;;) pause(); return NULL; }

static int child_status(pid_t pid) { int s; while (waitpid(pid, &s, 0) < 0) if (errno != EINTR) return -1; return s; }

int main(int argc, char **argv) {
    if (argc > 1 && strcmp(argv[1], "exit") == 0) return atoi(argv[2]);
    char dir[] = "/tmp/calls.XXXXXX";
    say("mkdtemp", mkdtemp(dir) && chdir(dir) == 0);

    // Memory
    long page = sysconf(_SC_PAGESIZE);
    char *m = mmap(NULL, 64 << 20, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    say("anonymous mapping of 64 MB", m != MAP_FAILED && (memset(m, 1, 64 << 20), m[(64 << 20) - 1] == 1));
    say("unmapping", munmap(m, 64 << 20) == 0);
    void *reserve = mmap(NULL, 1ul << 36, PROT_NONE, MAP_PRIVATE | MAP_ANONYMOUS | MAP_NORESERVE, -1, 0);
    say("reserving 64 GB of addresses", reserve != MAP_FAILED); if (reserve != MAP_FAILED) munmap(reserve, 1ul << 36);
    int fd = open("shared", O_RDWR | O_CREAT, 0600);
    say("ftruncate", ftruncate(fd, page) == 0);
    int *shared = mmap(NULL, page, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    pid_t pid = fork(); if (pid == 0) { shared[0] = 42; _exit(0); }
    child_status(pid); int got = 0;
    say("a shared file mapping is seen after fork and in the file", shared[0] == 42 && pread(fd, &got, 4, 0) == 4 && got == 42);
    char *grown = mmap(NULL, page, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0); grown[0] = 5;
    grown = mremap(grown, page, 4 * page, MREMAP_MAYMOVE); say("mremap", grown != MAP_FAILED && grown[0] == 5);
#ifdef __aarch64__
    unsigned int *code = mmap(NULL, page, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    code[0] = 0x528002a0; code[1] = 0xd65f03c0; // mov w0, #21; ret
    int executable = mprotect(code, page, PROT_READ | PROT_EXEC) == 0; __builtin___clear_cache((char *)code, (char *)(code + 2));
    say("code made at run time executes", executable && ((int (*)(void))code)() == 21);
#endif
    int shm = shm_open("/calls-test", O_RDWR | O_CREAT, 0600); say("shm_open", shm >= 0 && ftruncate(shm, page) == 0 && shm_unlink("/calls-test") == 0);
    int id = shmget(IPC_PRIVATE, 4096, IPC_CREAT | 0600); void *at = id >= 0 ? shmat(id, NULL, 0) : (void *)-1;
    say("System V shared memory", at != (void *)-1 && (strcpy(at, "x"), shmdt(at) == 0) && shmctl(id, IPC_RMID, NULL) == 0);
    int mem = memfd_create("calls", MFD_CLOEXEC); say("memfd_create", mem >= 0 && write(mem, "abc", 3) == 3);

    // Signals
    struct sigaction act = { .sa_handler = count }; sigaction(SIGUSR1, &act, NULL); seen = 0; raise(SIGUSR1); say("signal handler", seen == 1);
    stack_t other = { .ss_sp = malloc(65536), .ss_size = 65536 }; sigaltstack(&other, NULL);
    act.sa_handler = jump; act.sa_flags = SA_ONSTACK; sigaction(SIGSEGV, &act, NULL);
    if (sigsetjmp(back, 1) == 0) *(volatile int *)0 = 1;
    say("a segmentation fault is caught on another stack", seen == SIGSEGV); signal(SIGSEGV, SIG_DFL);
    act.sa_handler = count; act.sa_flags = 0; sigaction(SIGALRM, &act, NULL); seen = 0;
    struct timespec nap = { 2, 0 }; ualarm(50000, 0); int cut = nanosleep(&nap, NULL); say("a timer interrupts a sleep", cut < 0 && errno == EINTR && seen == 1);
    signal(SIGPIPE, SIG_IGN); int p[2]; say("pipe2", pipe2(p, O_CLOEXEC) == 0); close(p[0]); say("writing to a closed pipe is EPIPE", write(p[1], "x", 1) < 0 && errno == EPIPE); close(p[1]);
    sigset_t set; sigemptyset(&set); sigaddset(&set, SIGUSR2); sigprocmask(SIG_BLOCK, &set, NULL); int sfd = signalfd(-1, &set, SFD_CLOEXEC);
    kill(getpid(), SIGUSR2); struct signalfd_siginfo info; say("signalfd", sfd >= 0 && read(sfd, &info, sizeof info) == sizeof info && info.ssi_signo == SIGUSR2);

    // Threads
    pthread_t threads[64]; int made = 0, right = 1; void *back_value;
    for (long i = 0; i < 64; i++) made += pthread_create(&threads[i], NULL, worker, (void *)i) == 0;
    for (int i = 0; i < made; i++) { pthread_join(threads[i], &back_value); right &= (long)back_value == 1; }
    say("64 threads with locks, a condition and thread-local data", made == 64 && right && total == 128000 && mine == 7);
    pthread_t stuck; pthread_create(&stuck, NULL, forever, NULL); pthread_cancel(stuck); pthread_join(stuck, &back_value); say("a thread is cancelled", back_value == PTHREAD_CANCELED);
    sem_t *shared_sem = mmap(NULL, page, PROT_READ | PROT_WRITE, MAP_SHARED | MAP_ANONYMOUS, -1, 0); sem_init(shared_sem, 1, 0);
    pid = fork(); if (pid == 0) { sem_post(shared_sem); _exit(0); } say("a semaphore between processes", sem_wait(shared_sem) == 0); child_status(pid);

    // Processes
    pid = vfork(); if (pid == 0) { execl("/proc/self/exe", "calls", "exit", "5", (char *)NULL); _exit(99); } int s = child_status(pid);
    say("vfork and a start through /proc/self/exe", WIFEXITED(s) && WEXITSTATUS(s) == 5);
    posix_spawn_file_actions_t actions; posix_spawn_file_actions_init(&actions); posix_spawn_file_actions_addopen(&actions, 1, "spawned", O_WRONLY | O_CREAT, 0600); posix_spawn_file_actions_addchdir_np(&actions, "/usr/share");
    // the directory is changed after the file was opened, in the order of the actions
    char *args[] = { "pwd", NULL }; int rc = posix_spawnp(&pid, "pwd", &actions, NULL, args, environ); s = rc ? -1 : child_status(pid);
    char text[256] = ""; int out = open("spawned", O_RDONLY); if (out >= 0) { ssize_t n = read(out, text, 255); text[n > 0 ? n : 0] = 0; } errno = rc ? rc : errno;
    say("posix_spawn in another directory", rc == 0 && s == 0 && strstr(text, "/usr/share"));
    say("an unknown program is ENOENT", execl("/usr/bin/no-such-program", "x", (char *)NULL) < 0 && errno == ENOENT);
    FILE *f = fopen("plain", "w"); fputs("not a program\n", f); fclose(f); chmod("plain", 0644); say("a file without the mode is EACCES", execl("./plain", "x", (char *)NULL) < 0 && errno == EACCES);
    struct rlimit limit; say("getrlimit", getrlimit(RLIMIT_NOFILE, &limit) == 0 && limit.rlim_cur >= 256);

    // Files
    say("a hard link", link("plain", "second") == 0);
    struct stat a, b; say("it counts two and has one inode number", stat("plain", &a) == 0 && stat("second", &b) == 0 && a.st_ino == b.st_ino && b.st_nlink == 2);
    f = fopen("plain", "a"); fputs("more\n", f); fclose(f); memset(text, 0, sizeof text); out = open("second", O_RDONLY); read(out, text, 255); close(out); say("what is written to one name is under the other", strstr(text, "more") != NULL);
    say("renameat2 does not replace", renameat2(AT_FDCWD, "plain", AT_FDCWD, "shared", RENAME_NOREPLACE) < 0 && errno == EEXIST);
    say("symlink and readlink", symlink("/etc/os-release", "abs") == 0 && readlink("abs", text, 255) == 15 && access("abs", R_OK) == 0);
    say("a file without a name", (out = open(".", O_TMPFILE | O_RDWR, 0600)) >= 0 || errno == EOPNOTSUPP); close(out);
    int l1 = open("lock", O_RDWR | O_CREAT, 0600), l2 = open("lock", O_RDWR); say("flock", flock(l1, LOCK_EX | LOCK_NB) == 0 && flock(l2, LOCK_EX | LOCK_NB) < 0 && errno == EWOULDBLOCK);
    struct flock fl = { .l_type = F_WRLCK, .l_whence = SEEK_SET, .l_len = 1 }; say("fcntl lock", fcntl(l1, F_SETLK, &fl) == 0);
    say("a file with a hole", ftruncate(l1, 1l << 32) == 0 && stat("lock", &a) == 0 && a.st_size == 1l << 32 && a.st_blocks < 100);
    say("mkfifo", mkfifo("fifo", 0600) == 0);
    int watch = inotify_init1(IN_NONBLOCK | IN_CLOEXEC); say("inotify", watch >= 0 && inotify_add_watch(watch, ".", IN_CREATE) > 0 && close(open("new", O_CREAT | O_WRONLY, 0600)) == 0 && read(watch, text, 255) > 0);
    char copied[8] = ""; int from = open("abs", O_RDONLY), to = open("copy", O_RDWR | O_CREAT, 0600); long n = copy_file_range(from, NULL, to, NULL, 7, 0); say("copy_file_range", n == 7 && pread(to, copied, 7, 0) == 7);

    // Waiting and sockets
    int ep = epoll_create1(EPOLL_CLOEXEC), ev = eventfd(0, EFD_CLOEXEC), tm = timerfd_create(CLOCK_MONOTONIC, TFD_CLOEXEC); struct epoll_event e = { .events = EPOLLIN }; epoll_ctl(ep, EPOLL_CTL_ADD, ev, &e); epoll_ctl(ep, EPOLL_CTL_ADD, tm, &e);
    struct itimerspec soon = { .it_value = { 0, 1000000 } }; timerfd_settime(tm, 0, &soon, NULL); say("epoll, eventfd and timerfd", epoll_wait(ep, &e, 1, 2000) == 1);
    struct sockaddr_un ad = { .sun_family = AF_UNIX }; snprintf(ad.sun_path, sizeof ad.sun_path, "%s/s", dir); int srv = socket(AF_UNIX, SOCK_STREAM, 0), cli = socket(AF_UNIX, SOCK_STREAM, 0);
    say("a Unix socket", bind(srv, (void *)&ad, sizeof ad) == 0 && listen(srv, 1) == 0 && connect(cli, (void *)&ad, sizeof ad) == 0);
    int con = accept(srv, NULL, NULL); say("accept", con >= 0 && write(cli, "hi", 2) == 2 && read(con, text, 2) == 2);

    // Calls that Android refuses or that are newer than it: an error, never the end of the program
    errno = 0; say("openat2 answers", answers(syscall(437, AT_FDCWD, ".", NULL, 0)));
    errno = 0; say("faccessat2 answers", answers(syscall(439, AT_FDCWD, ".", R_OK, AT_EACCESS)));
    errno = 0; say("clone3 answers", answers(syscall(435, NULL, 0)));
    errno = 0; say("close_range answers", answers(syscall(436, 900, 901, 0)));
    errno = 0; say("io_uring_setup answers", answers(syscall(425, 1, NULL)));
    errno = 0; say("pidfd_open answers", answers(syscall(434, getpid(), 0)));
    errno = 0; say("rseq answers", answers(syscall(SYS_rseq, NULL, 0, 0, 0)));
    errno = 0; say("fanotify_init answers", answers(syscall(SYS_fanotify_init, 0, 0)));
    errno = 0; say("setuid to itself", setuid(getuid()) == 0);
    void *lib = dlopen("libz.so.1", RTLD_NOW); say("dlopen", lib && dlsym(lib, "zlibVersion"));
    return bad;
}
