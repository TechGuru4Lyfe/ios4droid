#include <stddef.h>
#include <stdint.h>
typedef uint32_t CCOperation, CCAlgorithm; typedef int32_t CCCryptorStatus;
enum { kCCEncrypt = 0, kCCDecrypt = 1 }; enum { kCCAlgorithmAES = 0 }; enum { kCCSuccess = 0 };
CCCryptorStatus CCCrypt(CCOperation op, CCAlgorithm alg, uint32_t opts, const void *key, size_t klen, const void *iv, const void *in, size_t inlen, void *out, size_t outavail, size_t *moved);
void sh_digest(int which, const void *p, size_t n, unsigned char *out);
void sh_hmac_sha1(const void *k, size_t kn, const void *p, size_t n, unsigned char *out);
