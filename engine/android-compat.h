#pragma once
#ifndef __ASSEMBLER__
int shm_open(const char *, int, unsigned); int shm_unlink(const char *);
/* bionic signs the return address it keeps in a jmp_buf. Armv9 cores (Tensor G4 and later among them) trap with SIGILL
 * in siglongjmp when it does not check out, which QEMU's coroutine switches run into. These save the same registers
 * and sign nothing. Only memory preallocation asks for the signal mask, and the app does not use it. */
#include <setjmp.h>
#undef sigsetjmp
#undef siglongjmp
int qa_setjmp(long *) __attribute__((returns_twice)); void qa_longjmp(long *, int) __attribute__((noreturn));
#define sigsetjmp(env, mask) qa_setjmp((long *)(env))
#define siglongjmp(env, value) qa_longjmp((long *)(env), (value))
#endif
