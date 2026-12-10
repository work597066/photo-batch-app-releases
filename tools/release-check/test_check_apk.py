"""check_apk.py 的測試。用 repo 內的真實 APK，另外做一支「誤帶授權模組」的假 APK。

執行：python3 -m unittest -v tools/release-check/test_check_apk.py
"""
import os
import shutil
import sys
import tempfile
import unittest
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
sys.path.insert(0, HERE)
import check_apk  # noqa: E402

BETA12 = os.path.join(ROOT, "PhotoBatch-0.1.11-beta12.apk")
BETA11_DEBUG = os.path.join(ROOT, "PhotoBatch-0.1.10-beta11-debug.apk")
CERT = "BE:92:A6:47:2F:4D:FD:FB:97:A3:CA:32:C4:8B:62:9B:D8:F0:4E:13:A0:63:BC:D5:1C:FA:E5:DF:9E:03:B4:AA"


def results(rows):
    return {item: ok for item, _w, _g, ok in rows}


class RealApkTest(unittest.TestCase):
    def test_beta12_matches_release_record(self):
        rows = check_apk.check(BETA12, {
            "applicationId": "tw.ai_lab.screenshotbatch", "versionCode": 12,
            "versionName": "0.1.11-beta12", "signingCertSha256": CERT,
            "forbiddenClassPatterns": ["licen[cs]e"]})
        self.assertTrue(all(results(rows).values()), rows)

    def test_wrong_ship_is_caught(self):
        """步驟 15 的教訓：拿錯那支（debug 版、舊金鑰）一定要被擋下。"""
        rows = check_apk.check(BETA11_DEBUG, {
            "applicationId": "tw.ai_lab.screenshotbatch", "signingCertSha256": CERT})
        r = results(rows)
        self.assertFalse(r["套件名稱"])
        self.assertFalse(r["簽章憑證 SHA-256"])


class FakeApkTest(unittest.TestCase):
    """在 beta12 複本裡塞入假的授權類別與 release-info，模擬步驟 15 的錯誤。"""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.apk = os.path.join(self.tmp, "fake.apk")
        shutil.copy(BETA12, self.apk)
        with zipfile.ZipFile(self.apk, "a") as zf:
            zf.writestr("classes9.dex",
                        b"dex\n035\x00 Ltw/ai_lab/zhuatu/license/LicenseModule; ")
            zf.writestr("assets/release-info.properties",
                        "# 測試\nbrand=smart_gift\nflavor=trial\nlicenseModule=true\n")

    def tearDown(self):
        shutil.rmtree(self.tmp)

    def test_license_module_detected(self):
        rows = check_apk.check(self.apk, {"forbiddenClassPatterns": ["licen[cs]e"]})
        self.assertFalse(results(rows)["不可帶入：licen[cs]e"])

    def test_release_info_compared(self):
        rows = check_apk.check(self.apk, {"releaseInfo": {
            "brand": "smart_gift", "flavor": "release", "licenseModule": "false"}})
        r = results(rows)
        self.assertTrue(r["release-info：brand"])
        self.assertFalse(r["release-info：flavor"])
        self.assertFalse(r["release-info：licenseModule"])

    def test_missing_release_info_fails(self):
        rows = check_apk.check(BETA12, {"releaseInfo": {"brand": "smart_gift"}})
        self.assertFalse(results(rows)["release-info：brand"])


if __name__ == "__main__":
    unittest.main()
