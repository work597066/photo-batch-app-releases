#!/usr/bin/env python3
"""交件前檢查：確認這支 APK 就是「正確那艘船」。

只用 Python 標準庫，不需要 Android SDK。讀 APK 本身，不安裝、不執行。

檢查項目（每項對照「交件單」JSON 的期望值）：
  1. 套件名稱（applicationId）
  2. 版號 versionCode、版名 versionName
  3. 簽章憑證 SHA-256（v2 簽章區塊；沒有時改讀 v1 的 META-INF/*.RSA）
  4. 不可帶入的模組（例如授權模組）：在 classes*.dex 找類別名稱
  5. 品牌與 flavor：讀 APK 內 assets/release-info.properties（規格見 SPEC.md）

用法：
  python3 check_apk.py <APK> <交件單.json>
結束代碼：全部通過 0；有任何一項不符 1；檔案讀不到 2。
"""
import hashlib
import json
import re
import struct
import subprocess
import sys
import tempfile
import zipfile

# ---------- 1. 讀 AndroidManifest.xml（二進位 AXML） ----------

ANDROID_NS_ATTRS = {"versionCode", "versionName", "package"}


def _read_string_pool(data, off):
    _type, header_size, chunk_size = struct.unpack_from("<HHI", data, off)
    count, _style_count, flags, strings_start, _styles_start = struct.unpack_from(
        "<IIIII", data, off + 8)
    utf8 = bool(flags & 0x100)
    offsets = struct.unpack_from("<%dI" % count, data, off + header_size)
    base = off + strings_start
    out = []
    for o in offsets:
        p = base + o
        if utf8:
            n = data[p]
            p += 2 if n & 0x80 else 1  # UTF-16 長度（略過）
            n = data[p]
            if n & 0x80:
                n = ((n & 0x7F) << 8) | data[p + 1]
                p += 2
            else:
                p += 1
            out.append(data[p:p + n].decode("utf-8", "replace"))
        else:
            n = struct.unpack_from("<H", data, p)[0]
            p += 2
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", data, p)[0]
                p += 2
            out.append(data[p:p + n * 2].decode("utf-16-le", "replace"))
    return out, off + chunk_size


def read_manifest(data):
    """回傳 <manifest> 標籤上的 package、versionCode、versionName。"""
    _t, header_size, total = struct.unpack_from("<HHI", data, 0)
    off = header_size
    strings = []
    while off < total:
        ctype, chsize, csize = struct.unpack_from("<HHI", data, off)
        if ctype == 0x0001:  # 字串池
            strings, _ = _read_string_pool(data, off)
        elif ctype == 0x0102:  # 開始標籤
            name_idx = struct.unpack_from("<I", data, off + 20)[0]
            if strings[name_idx] == "manifest":
                attr_start, attr_size, attr_count = struct.unpack_from(
                    "<HHH", data, off + 24)
                result = {}
                p = off + 16 + attr_start
                for i in range(attr_count):
                    a = p + i * attr_size
                    _ns, aname, raw, _sz, _r, dtype, dval = struct.unpack_from(
                        "<IIIHBBI", data, a)
                    key = strings[aname]
                    if key not in ANDROID_NS_ATTRS:
                        continue
                    if dtype == 0x03:  # 字串
                        result[key] = strings[dval]
                    elif dtype in (0x10, 0x11):  # 整數
                        result[key] = dval
                    elif raw != 0xFFFFFFFF:
                        result[key] = strings[raw]
                return result
        off += csize
    return {}


# ---------- 2. 簽章憑證 SHA-256 ----------

APK_SIG_MAGIC = b"APK Sig Block 42"
V2_ID, V3_ID = 0x7109871A, 0xF05368C0


def _len_prefixed(buf, p):
    n = struct.unpack_from("<I", buf, p)[0]
    return buf[p + 4:p + 4 + n], p + 4 + n


def _certs_from_scheme(value):
    certs = []
    signers, _ = _len_prefixed(value, 0)
    p = 0
    while p < len(signers):
        signer, p = _len_prefixed(signers, p)
        signed_data, _ = _len_prefixed(signer, 0)
        _digests, q = _len_prefixed(signed_data, 0)
        cert_seq, _ = _len_prefixed(signed_data, q)
        c = 0
        while c < len(cert_seq):
            cert, c = _len_prefixed(cert_seq, c)
            certs.append(cert)
    return certs


def signing_certs_v2(apk_bytes):
    eocd = apk_bytes.rfind(b"PK\x05\x06")
    if eocd < 0:
        return []
    cd_offset = struct.unpack_from("<I", apk_bytes, eocd + 16)[0]
    if apk_bytes[cd_offset - 16:cd_offset] != APK_SIG_MAGIC:
        return []
    block_size = struct.unpack_from("<Q", apk_bytes, cd_offset - 24)[0]
    start = cd_offset - block_size - 8
    p, end = start + 8, cd_offset - 24
    found = {}
    while p < end:
        n = struct.unpack_from("<Q", apk_bytes, p)[0]
        pid = struct.unpack_from("<I", apk_bytes, p + 8)[0]
        found[pid] = apk_bytes[p + 12:p + 8 + n]
        p += 8 + n
    for scheme in (V3_ID, V2_ID):
        if scheme in found:
            return _certs_from_scheme(found[scheme])
    return []


def signing_certs_v1(zf):
    certs = []
    for name in zf.namelist():
        if re.match(r"META-INF/[^/]+\.(RSA|DSA|EC)$", name):
            with tempfile.NamedTemporaryFile(suffix=".p7b") as f:
                f.write(zf.read(name))
                f.flush()
                pem = subprocess.run(
                    ["openssl", "pkcs7", "-inform", "DER", "-in", f.name,
                     "-print_certs"], capture_output=True, check=False).stdout
                der = subprocess.run(
                    ["openssl", "x509", "-outform", "DER"], input=pem,
                    capture_output=True, check=False).stdout
                if der:
                    certs.append(der)
    return certs


def fingerprint(der):
    h = hashlib.sha256(der).hexdigest().upper()
    return ":".join(h[i:i + 2] for i in range(0, len(h), 2))


# ---------- 3. dex 內的類別名稱 ----------

CLASS_RE = re.compile(rb"L[A-Za-z0-9_/$]+;")


def dex_classes(zf):
    names = set()
    for n in zf.namelist():
        if re.match(r"classes\d*\.dex$", n):
            for m in CLASS_RE.findall(zf.read(n)):
                names.add(m.decode("ascii"))
    return names


# ---------- 4. release-info.properties ----------

def read_release_info(zf):
    try:
        text = zf.read("assets/release-info.properties").decode("utf-8")
    except KeyError:
        return None
    info = {}
    for line in text.splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            info[k.strip()] = v.strip()
    return info


# ---------- 主程式 ----------

def check(apk_path, expect):
    rows = []  # (項目, 期望, 實際, 通過)

    def add(item, want, got):
        rows.append((item, str(want), str(got), str(want) == str(got)))

    with open(apk_path, "rb") as f:
        apk_bytes = f.read()
    with zipfile.ZipFile(apk_path) as zf:
        man = read_manifest(zf.read("AndroidManifest.xml"))
        if "applicationId" in expect:
            add("套件名稱", expect["applicationId"], man.get("package", "（讀不到）"))
        if "versionCode" in expect:
            add("版號 versionCode", expect["versionCode"], man.get("versionCode", "（讀不到）"))
        if "versionName" in expect:
            add("版名 versionName", expect["versionName"], man.get("versionName", "（讀不到）"))

        if "signingCertSha256" in expect:
            certs = signing_certs_v2(apk_bytes) or signing_certs_v1(zf)
            got = fingerprint(certs[0]) if certs else "（沒有簽章）"
            add("簽章憑證 SHA-256", expect["signingCertSha256"].upper(), got)

        forbidden = expect.get("forbiddenClassPatterns", [])
        if forbidden:
            classes = dex_classes(zf)
            for pat in forbidden:
                rx = re.compile(pat, re.IGNORECASE)
                hits = sorted(c for c in classes if rx.search(c))
                shown = "、".join(hits[:3]) + ("…" if len(hits) > 3 else "")
                rows.append(("不可帶入：" + pat, "0 個類別",
                             "%d 個%s" % (len(hits), "（" + shown + "）" if hits else ""),
                             not hits))

        want_info = expect.get("releaseInfo")
        if want_info:
            info = read_release_info(zf)
            for k, v in want_info.items():
                got = "（APK 沒有 release-info.properties）" if info is None else info.get(k, "（沒有這個欄位）")
                add("release-info：" + k, v, got)

    return rows


def print_table(apk_path, rows):
    print("APK：%s" % apk_path)
    print("| 項目 | 期望 | 實際 | 結果 |")
    print("| --- | --- | --- | --- |")
    for item, want, got, ok in rows:
        print("| %s | %s | %s | %s |" % (item, want, got, "✅ 通過" if ok else "❌ 不符"))
    bad = sum(1 for r in rows if not r[3])
    print()
    print("結論：%s" % ("全部通過，可以交件。" if bad == 0 else "%d 項不符，不要交件。" % bad))
    return bad


def main(argv):
    if len(argv) != 3:
        print(__doc__)
        return 2
    try:
        with open(argv[2], encoding="utf-8") as f:
            expect = json.load(f)
        rows = check(argv[1], expect)
    except (OSError, zipfile.BadZipFile, KeyError, ValueError) as e:
        print("讀不到檔案或格式錯誤：%s" % e)
        return 2
    return 1 if print_table(argv[1], rows) else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
