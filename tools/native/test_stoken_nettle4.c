/* Host-side regression test for the Nettle 4 stoken adapter. */
#include <assert.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>

#include "stoken-internal.h"

int main(void)
{
    static const uint8_t input[] = "abc";
    static const uint8_t sha1[] = {
        0xa9, 0x99, 0x3e, 0x36, 0x47, 0x06, 0x81, 0x6a, 0xba, 0x3e,
        0x25, 0x71, 0x78, 0x50, 0xc2, 0x6c, 0x9c, 0xd0, 0xd8, 0x9d,
    };
    static const uint8_t sha256[] = {
        0xba, 0x78, 0x16, 0xbf, 0x8f, 0x01, 0xcf, 0xea, 0x41, 0x41, 0x40,
        0xde, 0x5d, 0xae, 0x22, 0x23, 0xb0, 0x03, 0x61, 0xa3, 0x96, 0x17,
        0x7a, 0x9c, 0xb4, 0x10, 0xff, 0x61, 0xf2, 0x00, 0x15, 0xad,
    };
    uint8_t output[32];
    stc_sha1_hash(output, input, 3, (const uint8_t *)NULL);
    assert(memcmp(sha1, output, sizeof(sha1)) == 0);
    stc_sha256_hash(output, input, 3, (const uint8_t *)NULL);
    assert(memcmp(sha256, output, sizeof(sha256)) == 0);

    unsigned long length = sizeof(output);
    assert(stc_b64_decode((const uint8_t *)"YWJjAA==", 8, output, &length) == ERR_NONE);
    assert(length == sizeof(input) && memcmp(input, output, length) == 0);
    assert(stc_b64_decode((const uint8_t *)"!", 1, output, &length) == ERR_GENERAL);
    length = 2;
    assert(stc_b64_decode((const uint8_t *)"YWJjAA==", 8, output, &length) == ERR_GENERAL);
    return 0;
}
