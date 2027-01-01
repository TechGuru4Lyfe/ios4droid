/* bionic has no POSIX shared memory objects: QEMU only wants an anonymous fd. */
#define _GNU_SOURCE
#include <sys/mman.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <errno.h>
int shm_open(const char *n, int f, unsigned m) { return syscall(__NR_memfd_create, "qemu", 1); }
int shm_unlink(const char *n) { return 0; }
