#!/usr/bin/env python3
"""Exercise the JNI trust policy with OpenConnect 9.21 and loopback TLS fixtures."""

from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
import shlex
import ssl
import subprocess
import tempfile
from threading import Thread

ROOT = Path(__file__).resolve().parents[2]

CLIENT = r"""
#include "anyconnect_trust.h"
#include <iostream>

struct TestState {
    bool rejected = false;
    int submitted = 0;
};

int reject(void *opaque, const char *) {
    return reject_anyconnect_certificate(static_cast<TestState *>(opaque)->rejected);
}

int auth(void *opaque, oc_auth_form *) {
    ++static_cast<TestState *>(opaque)->submitted;
    return OC_FORM_RESULT_CANCELLED;
}

void progress(void *, int, const char *, ...) {}

int main(int argc, char **argv) {
    if (argc != 3 || openconnect_init_ssl()) return 1;
    TestState state;
    auto *info = openconnect_vpninfo_new("HybridNest TLS test", reject, nullptr, auth, progress, &state);
    if (!info || configure_android_trust(info, "") ||
        !configure_android_trust(info, argv[1]) || openconnect_parse_url(info, argv[2])) return 2;
    openconnect_obtain_cookie(info);
    openconnect_vpninfo_free(info);
    std::cout << state.rejected << " " << state.submitted << "\n";
}
"""


def openssl(*args):
    subprocess.run(["openssl", *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)


def issue(work, name, issuer, hostname, expired=False):
    key, csr, cert = (work / f"{name}.{ext}" for ext in ("key", "csr", "crt"))
    openssl("req", "-new", "-nodes", "-newkey", "rsa:2048", "-keyout", key,
            "-out", csr, "-subj", f"/CN={hostname}")
    ext = work / "extensions"
    ext.write_text(f"[server]\nsubjectAltName=DNS:{hostname}\nextendedKeyUsage=serverAuth\n")
    database = work / f"{name}.index"
    database.touch()
    serial = work / "serial"
    if not serial.exists():
        serial.write_text("10\n")
    config = work / "ca.cnf"
    config.write_text(f"[ca]\ndefault_ca=issuer\n[issuer]\nprivate_key={issuer}.key\n"
                      f"certificate={issuer}.crt\nnew_certs_dir={work}\n"
                      f"database={database}\nserial={serial}\ndefault_md=sha256\n"
                      "policy=policy\n[policy]\ncommonName=supplied\n")
    dates = ("-startdate", "20000101000000Z", "-enddate", "20010101000000Z") if expired else ("-days", "2")
    openssl("ca", "-batch", "-config", config, "-extfile", ext, "-extensions", "server",
            "-in", csr, "-out", cert, *dates)
    return cert, key


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        self.server.requests += 1
        self.rfile.read(int(self.headers.get("Content-Length", "0")))
        body = (b'<config-auth client="vpn" type="auth-request"><auth id="main">'
                b'<form method="post" action="/"><input type="text" name="username"/>'
                b'<input type="password" name="password"/></form></auth></config-auth>')
        self.send_response(200)
        self.send_header("Content-Type", "text/xml")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    do_GET = do_POST

    def log_message(self, *_):
        pass


def run_case(client, ca, cert, key, trusted, validation_callback=True):
    with HTTPServer(("127.0.0.1", 0), Handler) as server:
        server.requests = 0
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(cert, key)
        server.socket = ctx.wrap_socket(server.socket, server_side=True)
        worker = Thread(target=server.serve_forever)
        worker.start()
        try:
            result = subprocess.check_output(
                [client, ca, f"https://localhost:{server.server_port}/"], text=True, timeout=10)
        finally:
            server.shutdown()
            worker.join()
        expected = "0 1" if trusted else "1 0" if validation_callback else "0 0"
        assert result.strip() == expected, (cert, result)
        assert bool(server.requests) == trusted, cert


def main():
    subprocess.run(["pkg-config", "--exact-version=9.21", "openconnect"], check=True)
    flags = shlex.split(subprocess.check_output(["pkg-config", "--cflags", "--libs", "openconnect"], text=True))
    with tempfile.TemporaryDirectory(prefix="anyconnect-tls-") as tmp:
        work = Path(tmp)
        source, client = work / "client.cpp", work / "client"
        source.write_text(CLIENT)
        subprocess.run(["c++", "-std=c++17", "-I", ROOT / "app/src/main/cpp/include",
                        source, "-o", client, *flags], check=True)
        root, unknown = work / "trusted-root", work / "unknown-root"
        for issuer in (root, unknown):
            openssl("req", "-x509", "-nodes", "-newkey", "rsa:2048", "-days", "2",
                    "-keyout", f"{issuer}.key", "-out", f"{issuer}.crt", "-subj", f"/CN={issuer.name}",
                    "-addext", "basicConstraints=critical,CA:TRUE")
        for name, issuer, host, expired in (
            ("trusted", root, "localhost", False),
            ("untrusted", unknown, "localhost", False),
            ("wrong-host", root, "wrong.invalid", False),
            ("expired", root, "localhost", True),
        ):
            cert, key = issue(work, name, issuer, host, expired)
            run_case(client, f"{root}.crt", cert, key, name == "trusted")
            print(f"{name}: PASS")
            if name == "trusted":
                run_case(client, work / "missing-ca.pem", cert, key, False, validation_callback=False)
                print("missing CA bundle: PASS")
        self_signed = work / "self-signed"
        openssl("req", "-x509", "-nodes", "-newkey", "rsa:2048", "-days", "2",
                "-keyout", f"{self_signed}.key", "-out", f"{self_signed}.crt",
                "-subj", "/CN=localhost", "-addext", "subjectAltName=DNS:localhost")
        run_case(client, f"{root}.crt", f"{self_signed}.crt", f"{self_signed}.key", False)
        print("untrusted self-signed: PASS")



if __name__ == "__main__":
    main()
