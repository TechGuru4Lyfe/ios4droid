#include "ccrypt.h"
#include <openssl/evp.h>
#include <openssl/hmac.h>
CCCryptorStatus CCCrypt(CCOperation op, CCAlgorithm alg, uint32_t o, const void *key, size_t kl, const void *iv, const void *in, size_t n, void *out, size_t cap, size_t *moved){
 EVP_CIPHER_CTX *c=EVP_CIPHER_CTX_new(); int a=0,b=0;
 const EVP_CIPHER *t= kl==16?EVP_aes_128_cbc():kl==24?EVP_aes_192_cbc():EVP_aes_256_cbc();
 int ok=EVP_CipherInit_ex(c,t,0,key,iv,op==kCCEncrypt); EVP_CIPHER_CTX_set_padding(c,0);
 ok=ok&&EVP_CipherUpdate(c,out,&a,in,(int)n)&&EVP_CipherFinal_ex(c,(unsigned char*)out+a,&b);
 EVP_CIPHER_CTX_free(c); *moved=a+b; return ok?0:-1; }
void sh_digest(int w,const void*p,size_t n,unsigned char*o){ unsigned l; EVP_Digest(p,n,o,&l,w==1?EVP_sha1():EVP_sha256(),0);}
void sh_hmac_sha1(const void*k,size_t kn,const void*p,size_t n,unsigned char*o){unsigned l; HMAC(EVP_sha1(),k,(int)kn,p,n,o,&l);}
