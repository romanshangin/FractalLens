"""Contract checks for scripts/packaging/package_runtime.py."""

from pathlib import Path
import os
import plistlib
import struct
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import zipfile
import xml.etree.ElementTree as ElementTree


sys.path.insert(0, str(Path(__file__).resolve().parent))
import package_runtime


class PackageRuntimeContractTest(unittest.TestCase):

    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)

    def jar(self, name, entries):
        path = self.root / name
        with zipfile.ZipFile(path, "w") as archive:
            for entry, contents in entries.items():
                archive.writestr(entry, contents)
        return path

    @unittest.skipUnless(os.name == "nt", "Windows read-only deletion semantics")
    def test_package_cleanup_removes_read_only_launcher_before_next_build(self):
        output = self.root / "runtime-package"
        launcher = output / "images" / "FractalLens" / "FractalLens.exe"
        launcher.parent.mkdir(parents=True)
        launcher.write_bytes(b"previous generated launcher")
        launcher.chmod(0o444)
        with mock.patch.object(package_runtime, "TARGET", output):
            package_runtime.remove_package_output()
            self.assertFalse(output.exists())
            package_runtime.remove_package_output()

    def test_package_cleanup_propagates_failure_instead_of_ignoring_it(self):
        output = self.root / "runtime-package"
        output.mkdir()
        with mock.patch.object(package_runtime, "TARGET", output), \
                mock.patch.object(package_runtime.shutil, "rmtree", side_effect=PermissionError("locked")):
            with self.assertRaises(PermissionError):
                package_runtime.remove_package_output()

    def test_public_application_name_reaches_native_package_and_launchers(self):
        options = package_runtime.jpackage_common(
            "jpackage", "1.0", "modules", "input", "icon")
        self.assertEqual("FractalLens", options[options.index("--name") + 1])
        self.assertEqual("FractalLens contributors", options[options.index("--vendor") + 1])
        with mock.patch.object(package_runtime.sys, "platform", "darwin"):
            self.assertEqual(Path("image/Contents/MacOS/FractalLens"),
                             package_runtime.app_executable(Path("image")))
        with mock.patch.object(package_runtime.sys, "platform", "win32"):
            self.assertEqual(Path("image/FractalLens.exe"),
                             package_runtime.app_executable(Path("image")))

    def test_maven_and_packaged_launchers_use_the_pre_toolkit_entry_point(self):
        root = ElementTree.parse(package_runtime.ROOT / "pom.xml").getroot()
        namespace = {"m": "http://maven.apache.org/POM/4.0.0"}
        main_class = root.findtext("m:properties/m:fractal.mainClass", namespaces=namespace)
        expected = "com.shangin.fractal/com.shangin.fractal.app.FractalLauncher"
        self.assertEqual(expected, main_class)
        options = package_runtime.jpackage_common(
            "jpackage", "1.0", "modules", "input", "icon")
        self.assertEqual(expected, options[options.index("--module") + 1])

    def test_prism_pipeline_access_for_macos_focus_repaint(self):
        export = "--add-exports=javafx.graphics/com.sun.prism=com.shangin.fractal"
        root = ElementTree.parse(package_runtime.ROOT / "pom.xml").getroot()
        self.assertIn(export, [element.text for element in root.iter() if element.tag.endswith("}option")])
        for platform in ("darwin", "win32"):
            with mock.patch.object(package_runtime.sys, "platform", platform):
                options = package_runtime.jpackage_common("jpackage", "1.0", "modules", "input", "icon")
                self.assertEqual(platform == "darwin", export in options)

    def jdk_without_jmods(self):
        jdk = (self.root / "JDK with spaces").resolve()
        (jdk / "lib").mkdir(parents=True, exist_ok=True)
        (jdk / "lib/modules").touch()
        self.assertFalse((jdk / "jmods").exists())
        return jdk

    def template_extractor(self, jdk, template):
        def extract(command):
            resource = "jdk.jpackage/jdk/jpackage/internal/resources/Info-lite.plist.template"
            self.assertEqual([jdk / "bin/jimage", "extract", "--include", f"glob:/{resource}"],
                             command[:4])
            self.assertEqual("--dir", command[4])
            self.assertEqual(jdk / "lib/modules", command[6])
            target = Path(command[5]) / resource
            target.parent.mkdir(parents=True)
            target.write_text(template, encoding="utf-8")
        return extract

    def test_macos_resource_uses_runtime_without_jmods_and_preserves_template(self):
        template = ("<plist version='1.0'><dict>"
                    "<key>LSMinimumSystemVersion</key><string>10.11</string>"
                    "<key>CFBundleName</key><string>DEPLOY_BUNDLE_NAME</string>"
                    "</dict></plist>")
        jdk = self.jdk_without_jmods()
        with mock.patch.object(package_runtime, "run",
                               side_effect=self.template_extractor(jdk, template)) as extract:
            resources = package_runtime.stage_macos_resources(
                jdk / "bin/jpackage", self.root / "resources")
        extract.assert_called_once()
        self.assertFalse(Path(extract.call_args.args[0][5]).exists())
        actual = (resources / "Info.plist").read_text(encoding="utf-8")
        self.assertEqual(template.replace("10.11", "11.0"), actual)
        self.assertEqual("11.0", plistlib.loads(actual.encode())["LSMinimumSystemVersion"])

    def test_macos_resource_rejects_missing_or_duplicate_deployment_keys(self):
        jdk = self.jdk_without_jmods()
        key = "<key>LSMinimumSystemVersion</key><string>10.11</string>"
        for contents in ("<dict/>", key + key):
            with self.subTest(contents=contents):
                with mock.patch.object(package_runtime, "run",
                                       side_effect=self.template_extractor(jdk, contents)):
                    with self.assertRaisesRegex(RuntimeError, "exactly one"):
                        package_runtime.stage_macos_resources(
                            jdk / "bin/jpackage", self.root / "resources")
                self.assertFalse((self.root / "resources/Info.plist").exists())

    def test_macos_resource_never_lowers_a_newer_jdk_requirement(self):
        jdk = self.jdk_without_jmods()
        for version in ("12.0", "14.0", "unknown"):
            with self.subTest(version=version):
                template = f"<key>LSMinimumSystemVersion</key><string>{version}</string>"
                with mock.patch.object(package_runtime, "run",
                                       side_effect=self.template_extractor(jdk, template)):
                    with self.assertRaisesRegex(RuntimeError, "reassessment"):
                        package_runtime.stage_macos_resources(
                            jdk / "bin/jpackage", self.root / "resources")
                self.assertFalse((self.root / "resources/Info.plist").exists())

    def test_macos_resource_extraction_failure_does_not_write_an_override(self):
        jdk = self.jdk_without_jmods()
        failure = subprocess.CalledProcessError(1, "jimage")
        with mock.patch.object(package_runtime, "run", side_effect=failure):
            with self.assertRaises(subprocess.CalledProcessError):
                package_runtime.stage_macos_resources(
                    jdk / "bin/jpackage", self.root / "resources")
        self.assertFalse((self.root / "resources/Info.plist").exists())

    def test_macos_image_rejects_understated_or_missing_floor_before_launch(self):
        image = self.root / "FractalLens.app"
        executable = image / "Contents/MacOS/FractalLens"
        executable.parent.mkdir(parents=True)
        executable.touch()
        for version in (None, "10.11", "12.0"):
            with self.subTest(version=version):
                info = {"CFBundleIdentifier": "com.shangin.fractal"}
                if version is not None:
                    info["LSMinimumSystemVersion"] = version
                (image / "Contents/Info.plist").write_bytes(plistlib.dumps(info))
                with (mock.patch.object(package_runtime.sys, "platform", "darwin"),
                      mock.patch.object(package_runtime, "run") as launch):
                    with self.assertRaisesRegex(RuntimeError, "deployment floor"):
                        package_runtime.validate_image(image, self.root / "report")
                    launch.assert_not_called()

    def test_recognizes_versioned_and_platform_module_descriptors(self):
        regular = self.jar("regular.jar", {"module-info.class": b"module"})
        multi_release = self.jar(
            "multi.jar", {"META-INF/versions/25/module-info.class": b"module"})
        empty_javafx = self.jar("javafx-controls.jar", {"META-INF/MANIFEST.MF": b""})

        self.assertTrue(package_runtime.is_modular_jar(regular))
        self.assertTrue(package_runtime.is_modular_jar(multi_release))
        self.assertFalse(package_runtime.is_modular_jar(empty_javafx))

    def test_extracts_native_libraries_without_flattening_conflicts(self):
        first = self.jar("lwjgl-natives-test.jar", {"mac/libsample.dylib": b"one"})
        duplicate = self.jar("shaderc-natives-test.jar", {"other/libsample.dylib": b"one"})
        destination = self.root / "native"

        extracted = package_runtime.extract_natives([first, duplicate], destination)

        self.assertEqual([destination / "libsample.dylib"], extracted)
        conflicting = self.jar("other-natives-test.jar", {"libsample.dylib": b"two"})
        with self.assertRaisesRegex(RuntimeError, "Conflicting native library"):
            package_runtime.extract_natives([conflicting], destination)

    def test_wraps_png_in_a_windows_icon_container(self):
        png = (package_runtime.ROOT
               / "src/main/resources/com/shangin/fractal/app/icons/fractallens.png")
        icon = self.root / "icon.ico"

        package_runtime.create_windows_icon(png, icon)

        reserved, image_type, count = struct.unpack("<HHH", icon.read_bytes()[:6])
        self.assertEqual((0, 1, 1), (reserved, image_type, count))
        embedded = icon.read_bytes()[22:]
        self.assertEqual(b"\x89PNG\r\n\x1a\n", embedded[:8])
        self.assertEqual((256, 256), struct.unpack(">II", embedded[16:24]))

    def test_rejects_non_png_windows_icon_source(self):
        source = self.root / "icon.png"
        source.write_bytes(b"not a png")
        with self.assertRaisesRegex(RuntimeError, "not a PNG"):
            package_runtime.create_windows_icon(source, self.root / "icon.ico")

    def test_derives_numeric_package_version_from_maven_project(self):
        self.assertEqual("1.0", package_runtime.project_version())

    def test_uses_system_maven_when_the_wrapper_is_absent(self):
        with (mock.patch.object(package_runtime, "ROOT", self.root),
              mock.patch.object(package_runtime.shutil, "which", return_value="/tools/mvn")):
            self.assertEqual(Path("/tools/mvn"), package_runtime.maven_command())

    def test_stages_project_and_pinned_third_party_license_materials(self):
        destination = self.root / "licenses"

        staged = package_runtime.stage_license_materials(destination)

        expected = {"LICENSE", "THIRD-PARTY-LICENSES.txt", *package_runtime.LICENSE_SHA256}
        self.assertEqual(expected, {path.name for path in staged})
        self.assertEqual(expected, {path.name for path in destination.iterdir()})
        self.assertEqual(
            package_runtime.sha256(package_runtime.ROOT / "LICENSE"),
            package_runtime.sha256(destination / "LICENSE"))
        for name, digest in package_runtime.LICENSE_SHA256.items():
            self.assertEqual(digest, package_runtime.sha256(destination / name))

    def test_java_tool_option_preserves_cache_path_with_spaces(self):
        cache = self.root / "FractalLens cache"
        option = package_runtime.quote_java_tool_option(
            f"-Djavafx.cachedir={cache.as_posix()}")
        environment = dict(os.environ)
        environment["JAVA_TOOL_OPTIONS"] = option

        result = subprocess.run(
            [package_runtime.java_tool("java"), "-XshowSettings:properties", "-version"],
            capture_output=True, text=True, env=environment)

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn(f"javafx.cachedir = {cache.as_posix()}", result.stderr)


if __name__ == "__main__":
    unittest.main()
