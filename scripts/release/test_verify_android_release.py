import unittest
from dataclasses import replace
from verify_android_release import Apk, GateError, STABLE_CERT, STABLE_PACKAGE, manifest_commit, stable_manifest


class StableGate(unittest.TestCase):
    def setUp(self):
        self.base = Apk(STABLE_PACKAGE, 20, "0.3.6", 26, 35, STABLE_CERT, "a"*64, 900, False)
        self.new = replace(self.base, code=21, name="0.3.7", digest="b"*64, size=1000, build_commit="c"*40)

    def verify(self, new=None, **kw):
        data = dict(base=self.base, new=new or self.new, baseline_sha="a"*64,
                    tag="v0.3.7", commit="c"*40, asset="JianWen-0.3.7.apk")
        data.update(kw)
        return stable_manifest(**data)

    def test_exact_package_version_signer_and_asset(self):
        v = self.verify()
        self.assertEqual(v["versionCode"], 21)
        self.assertEqual(v["previousApkSha256"], self.base.digest)
        self.assertEqual(v["apkUrl"], "https://github.com/linjt0724-cloud/JianWen/releases/download/v0.3.7/JianWen-0.3.7.apk")

    def test_paper_debug_downgrade_and_changed_signer_refused(self):
        for candidate in (replace(self.new, package="com.ljt.news.paper"),
                          replace(self.new, debuggable=True), replace(self.new, signer="d"*64),
                          replace(self.new, code=20), replace(self.new, min_sdk=30),
                          replace(self.new, target_sdk=34)):
            with self.subTest(candidate=candidate), self.assertRaises(GateError):
                self.verify(candidate)

    def test_bad_release_coordinates_and_baseline_refused(self):
        for params in ({"tag":"v0.3.6"}, {"tag":"v0.3.7-paper"}, {"asset":"../pkg.apk"},
                       {"commit":"main"}, {"commit":"e"*40}, {"baseline_sha":"e"*64}):
            with self.subTest(params=params), self.assertRaises(GateError):
                self.verify(**params)

    def test_manifest_commit_is_unique_and_not_read_from_another_element(self):
        x = ('    E: meta-data (line=15)\n'
             '      A: android:name(0x01010003)="com.ljt.news.BUILD_COMMIT" (Raw: "com.ljt.news.BUILD_COMMIT")\n'
             '      A: android:value(0x01010024)="' + "c"*40 + '" (Raw: "' + "c"*40 + '")\n')
        self.assertEqual(manifest_commit(x), "c"*40)
        self.assertIsNone(manifest_commit(x + x))
        self.assertIsNone(manifest_commit(x.replace("meta-data", "activity")))


if __name__ == "__main__":
    unittest.main()
