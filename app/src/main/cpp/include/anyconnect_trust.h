#pragma once

#include <openconnect.h>

inline bool configure_android_trust(openconnect_info *vpninfo, const char *ca_file) {
    // The pinned Android GnuTLS build has no default trust file or directory.
    openconnect_set_system_trust(vpninfo, 0);
    return ca_file && *ca_file && openconnect_set_cafile(vpninfo, ca_file) == 0;
}

inline int reject_anyconnect_certificate(bool &rejected) {
    // OpenConnect invokes the callback only after normal validation has failed.
    rejected = true;
    return -1;
}
