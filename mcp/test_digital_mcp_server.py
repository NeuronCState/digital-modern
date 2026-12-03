import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch, Mock
from pathlib import Path
from unittest import mock

import digital_mcp_server as server


class DigitalMcpServerTest(unittest.TestCase):
    def test_build_inspect_and_testdata(self):
        design = {
            "elements": [
                {"id": "a", "type": "In", "label": "A", "x": 200, "y": 100},
                {"id": "b", "type": "In", "label": "B", "x": 200, "y": 140},
                {"id": "g", "type": "And", "x": 240, "y": 100},
                {"id": "y", "type": "Out", "label": "Y", "x": 340, "y": 120},
            ],
            "wires": [
                {"from": "a", "to": "g", "input": 0},
                {"from": "b", "to": "g", "input": 1},
                {"from": "g", "to": "y"},
            ],
            "tests": [
                {"inputs": {"A": 0, "B": 0}, "outputs": {"Y": 0}},
                {"inputs": {"A": 1, "B": 1}, "outputs": {"Y": 1}},
            ],
        }
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "and.dig"
            result = server.build_circuit(design, path)
            self.assertEqual(result["element_count"], 5)  # includes the generated Testcase
            self.assertEqual(result["wire_count"], 3)
            xml = path.read_text(encoding="utf-8")
            self.assertIn("A B Y", xml)
            self.assertIn("1 1 1", xml)
            self.assertEqual(server.inspect_circuit(path)["wire_count"], 3)

    def test_build_circuit_validation_errors(self):
        output = Path("dummy.dig")
        with self.assertRaisesRegex(server.ToolError, "design must be an object"):
            server.build_circuit([], output)

        with self.assertRaisesRegex(server.ToolError, "design.elements and design.wires must be arrays"):
            server.build_circuit({"elements": {}, "wires": []}, output)

        with self.assertRaisesRegex(server.ToolError, "each element needs a unique non-empty id"):
            server.build_circuit({"elements": [{"type": "In"}], "wires": []}, output)

        with self.assertRaisesRegex(server.ToolError, "each element needs a unique non-empty id"):
            server.build_circuit({"elements": [{"id": "a", "type": "In"}, {"id": "a", "type": "Out"}], "wires": []}, output)

        with self.assertRaisesRegex(server.ToolError, "invalid element type"):
            server.build_circuit({"elements": [{"id": "a", "type": "In valid"}], "wires": []}, output)

        with self.assertRaisesRegex(server.ToolError, "each wire must be an object"):
            server.build_circuit({"elements": [{"id": "a", "type": "In"}], "wires": ["not a dict"]}, output)

        with self.assertRaisesRegex(server.ToolError, "each wire needs from/to or p1/p2"):
            server.build_circuit({"elements": [{"id": "a", "type": "In"}], "wires": [{"from": "a"}]}, output)

    def test_input_path_errors(self):
        with self.assertRaisesRegex(server.ToolError, "path must be a non-empty string"):
            server._input_path("")
        with self.assertRaisesRegex(server.ToolError, "path must be a non-empty string"):
            server._input_path(None)

        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "nonexistent.dig"
            with self.assertRaisesRegex(server.ToolError, "file does not exist"):
                server._input_path(str(path))

            wrong_suffix = Path(directory) / "wrong.txt"
            wrong_suffix.touch()
            with self.assertRaisesRegex(server.ToolError, "expected a .dig file"):
                server._input_path(str(wrong_suffix), ".dig")

    def test_inspect_circuit_invalid_xml(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "malformed.dig"
            path.write_text("<circuit><unclosed_tag>", encoding="utf-8")
            with self.assertRaises(server.ToolError) as ctx:
                server.inspect_circuit(path)
            self.assertIn("invalid Digital XML", str(ctx.exception))

    def test_protocol_initialize_and_tools_list(self):
        self.assertEqual(server.SCHEMA["elements"][2]["type"], "And")
        names = {tool["name"] for tool in server.TOOLS}
        self.assertIn("digital_build_circuit", names)
        self.assertIn("digital_run_tests", names)
        self.assertIn("digital_export_simulation_image", names)
        self.assertIn("digital_export_truth_table_image", names)

    def test_response_is_one_jsonrpc_message_per_line(self):
        output = io.StringIO()
        with mock.patch.object(server.sys, "stdout", output):
            server.response(7, {"message": "line 1\nline 2"})
        lines = output.getvalue().splitlines()
        self.assertEqual(len(lines), 1)
        self.assertEqual(json.loads(lines[0])["id"], 7)


class ExportRenderedImageTest(unittest.TestCase):
    """digital_export_rendered_image / digital_load_circuit, mocked (no GUI)."""

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self._tmp.name)
        self.circuit = self.dir / "circuit.dig"
        self.circuit.write_text('<?xml version="1.0"?><circuit/></>', encoding="utf-8")

    def tearDown(self):
        self._tmp.cleanup()

    # --- tools/list presence and schemas ------------------------------------

    def test_new_tools_are_listed_with_schemas(self):
        tools = {tool["name"]: tool for tool in server.TOOLS}
        self.assertIn("digital_load_circuit", tools)
        self.assertIn("digital_export_rendered_image", tools)
        export_schema = tools["digital_export_rendered_image"]["inputSchema"]
        self.assertEqual(export_schema["required"], ["path"])
        fmt = export_schema["properties"]["format"]
        self.assertEqual(fmt["enum"], ["svg", "png"])
        self.assertEqual(fmt.get("default"), "png")
        self.assertIn("output_path", export_schema["properties"])
        load_schema = tools["digital_load_circuit"]["inputSchema"]
        self.assertEqual(load_schema["required"], ["path"])
        self.assertIn("app_path", load_schema["properties"])

    def test_format_is_validated_at_dispatch(self):
        with self.assertRaises(server.ToolError) as ctx:
            server.call_tool(
                "digital_export_rendered_image",
                {"path": str(self.circuit), "format": "gif"},
            )
        self.assertIn("format", str(ctx.exception))

    # --- output path validation ---------------------------------------------

    def test_output_path_validation(self):
        absolute = server._validated_output(str(self.dir / "out.png"), self.circuit)
        self.assertEqual(absolute, (self.dir / "out.png").resolve())
        relative_same_dir = server._validated_output("out.png", self.circuit)
        self.assertEqual(relative_same_dir.parent, self.circuit.resolve().parent)
        with self.assertRaises(server.ToolError):
            server._validated_output("../escape/out.png", self.circuit)
        with self.assertRaises(server.ToolError):
            server._validated_output("", self.circuit)

    # --- PNG converter command construction ----------------------------------

    def test_png_converter_command_construction(self):
        svg = self.dir / "c.svg"
        out = self.dir / "o.png"
        self.assertEqual(
            server._png_converter_command("/opt/homebrew/bin/rsvg-convert", svg, out),
            ["/opt/homebrew/bin/rsvg-convert", "-f", "png", "-o", str(out), str(svg)],
        )
        self.assertIn("2048", server._png_converter_command("/opt/homebrew/bin/rsvg-convert", svg, out, 2048))
        for name in ("magick", "convert"):
            self.assertEqual(
                server._png_converter_command(f"/usr/local/bin/{name}", svg, out),
                [f"/usr/local/bin/{name}", str(svg), str(out)],
            )
        self.assertEqual(
            server._png_converter_command("/opt/homebrew/bin/inkscape", svg, out),
            ["/opt/homebrew/bin/inkscape", str(svg), f"--export-filename={out}", "--export-format=png"],
        )

    def test_converter_resolution_prefers_environment_override(self):
        def which(name):
            # Pretend every named executable exists; PATH order still decides.
            return f"/fake/{name}" if name else None

        with mock.patch.object(server.shutil, "which", side_effect=which):
            self.assertEqual(server._resolve_svg_converter(), "/fake/rsvg-convert")
            with mock.patch.dict(os.environ, {"DIGITAL_SVG_CONVERTER": "/custom/conv"}):
                self.assertEqual(server._resolve_svg_converter(), "/custom/conv")

    def test_missing_converter_raises_clear_tool_error(self):
        env = dict(os.environ)
        env.pop("DIGITAL_SVG_CONVERTER", None)
        with mock.patch.object(server.shutil, "which", return_value=None), \
             mock.patch.dict(os.environ, env):
            with self.assertRaises(server.ToolError) as ctx:
                server._export_png(self.circuit, str(self.dir / "o.png"), 30)
        message = str(ctx.exception)
        self.assertIn("DIGITAL_SVG_CONVERTER", message)
        self.assertIn("rsvg-convert", message)

    # --- mocked orchestration (no GUI, no real binaries) --------------------

    def _fake_subprocess_run(self, calls):
        def fake_run(command, **kwargs):
            calls.append(list(command))
            argv0 = os.path.basename(str(command[0]))
            if argv0 in ("rsvg-convert", "magick", "convert", "inkscape"):
                if argv0 == "rsvg-convert":
                    target = command[command.index("-o") + 1]
                elif argv0 in ("magick", "convert"):
                    target = command[-1]
                else:
                    target = next(a.split("=", 1)[1] for a in command if a.startswith("--export-filename="))
                Path(target).write_text("", encoding="utf-8")
            else:
                target = command[command.index("-svg") + 1]
                Path(target).write_text("<svg></svg>", encoding="utf-8")

            class Completed:
                returncode = 0
                stdout = ""
                stderr = ""

            return Completed()

        return fake_run

    def test_export_png_orchestrates_svg_then_converter(self):
        calls = []
        with mock.patch.object(server.subprocess, "run", side_effect=self._fake_subprocess_run(calls)), \
             mock.patch.object(server.shutil, "which", return_value="/fake/rsvg-convert"):
            result = server.call_tool(
                "digital_export_rendered_image",
                {"path": str(self.circuit), "format": "png", "output_path": str(self.dir / "o.png")},
            )
        self.assertEqual(result["format"], "png")
        self.assertTrue(Path(result["image_path"]).is_file())
        self.assertIn("rsvg-convert", os.path.basename(result["command"][0]))
        cli_step, convert_step = calls
        self.assertIn("-dig", cli_step)
        self.assertEqual(
            Path(cli_step[cli_step.index("-svg") + 1]).suffix,
            ".svg",
        )
        self.assertFalse(Path(cli_step[cli_step.index("-svg") + 1]).exists())
        self.assertEqual(convert_step[0], "/fake/rsvg-convert")

    def test_export_svg_dispatch_honors_output_path(self):
        calls = []
        with mock.patch.object(server.subprocess, "run", side_effect=self._fake_subprocess_run(calls)):
            result = server.call_tool(
                "digital_export_rendered_image",
                {"path": str(self.circuit), "format": "svg", "output_path": str(self.dir / "render.svg")},
            )
        self.assertEqual(result["format"], "svg")
        self.assertEqual(result["svg_path"], str((self.dir / "render.svg").resolve()))
        self.assertIn("CLI", calls[0])

    def test_render_circuit_compatibility_and_format_extension(self):
        calls = []
        with mock.patch.object(server.subprocess, "run", side_effect=self._fake_subprocess_run(calls)):
            legacy = server.call_tool("digital_render_circuit", {"path": str(self.circuit)})
        self.assertEqual(set(legacy), {"svg_path", "command"})  # unchanged legacy shape
        calls.clear()
        with mock.patch.object(server.subprocess, "run", side_effect=self._fake_subprocess_run(calls)), \
             mock.patch.object(server.shutil, "which", return_value="/fake/rsvg-convert"):
            png = server.call_tool(
                "digital_render_circuit",
                {"path": str(self.circuit), "format": "png", "output_path": str(self.dir / "o.png")},
            )
        self.assertEqual(png["format"], "png")

    def test_simulation_export_applies_state_and_requests_high_resolution(self):
        calls = []
        with mock.patch.object(server.subprocess, "run", side_effect=self._fake_subprocess_run(calls)), \
             mock.patch.object(server.shutil, "which", return_value="/fake/rsvg-convert"):
            result = server.call_tool(
                "digital_export_simulation_image",
                {
                    "path": str(self.circuit),
                    "inputs": {"A": True, "B": 0},
                    "format": "png",
                    "output_path": str(self.dir / "simulation.png"),
                    "pixel_width": 4096,
                    "scale": 30,
                },
            )
        self.assertEqual(result["inputs"], "A=1,B=0")
        self.assertEqual(result["format"], "png")
        self.assertIn("snapshot", calls[0])
        self.assertEqual(calls[0][calls[0].index("-inputs") + 1], "A=1,B=0")
        self.assertEqual(calls[1][calls[1].index("-w") + 1], "4096")
        self.assertTrue(Path(result["image_path"]).is_file())

    def test_truth_table_export_returns_rows_and_validation(self):
        design = {
            "elements": [
                {"id": "a", "type": "In", "label": "A", "x": 100, "y": 100},
                {"id": "b", "type": "In", "label": "B", "x": 100, "y": 140},
                {"id": "y", "type": "Out", "label": "Y", "x": 240, "y": 120},
            ],
            "wires": [
                {"p1": {"x": 100, "y": 100}, "p2": {"x": 240, "y": 120}},
            ],
            "tests": [
                {"inputs": {"A": 0, "B": 0}, "outputs": {"Y": 0}},
                {"inputs": {"A": 1, "B": 0}, "outputs": {"Y": 1}},
            ],
        }
        path = self.dir / "table.dig"
        server.build_circuit(design, path)
        calls = []
        validation = {"passed": True, "exit_code": 0, "output": "unnamed: passed", "command": []}
        with mock.patch.object(server, "run_tests", return_value=validation), \
             mock.patch.object(server.subprocess, "run", side_effect=self._fake_subprocess_run(calls)), \
             mock.patch.object(server.shutil, "which", return_value="/fake/rsvg-convert"):
            result = server.call_tool(
                "digital_export_truth_table_image",
                {"path": str(path), "format": "png", "output_path": str(self.dir / "table.png")},
            )
        self.assertEqual(result["columns"], ["A", "B", "Y"])
        self.assertEqual(result["rows"], [["0", "0", "0"], ["1", "0", "1"]])
        self.assertTrue(result["validation"]["passed"])
        self.assertTrue(Path(result["image_path"]).is_file())

    @unittest.skipUnless(sys.platform == "darwin", "app launch requires macOS")
    def test_load_circuit_dispatch_and_open_compatibility(self):
        app = self.dir / "Digital.app"
        app.write_text("", encoding="utf-8")
        launched = []

        class FakePopen:
            def __init__(self, argv, **kwargs):
                launched.append(list(argv))

            def poll(self):
                return None

        with mock.patch.object(server.subprocess, "Popen", FakePopen), \
             mock.patch.dict(os.environ, {"DIGITAL_APP": str(app)}):
            loaded = server.call_tool("digital_load_circuit", {"path": str(self.circuit)})
            opened = server.call_tool("digital_open_circuit", {"path": str(self.circuit)})
        self.assertTrue(loaded["loaded"])
        self.assertEqual(loaded["app"], str(app.resolve()))
        self.assertEqual(loaded["path"], str(self.circuit.resolve()))
        self.assertEqual(loaded["launcher"], "managed-runtime")
        self.assertTrue(opened["opened"])
        self.assertEqual(opened["launcher"], "managed-runtime")
        self.assertIn("de.neemann.digital.gui.Main", launched[0])

    @patch("subprocess.run")
    @patch("digital_mcp_server._jar")
    @patch("digital_mcp_server._java")
    def test_render_svg_success(self, mock_java, mock_jar, mock_run):
        mock_java.return_value = "java"
        mock_jar.return_value = Path("Digital.jar")
        mock_run.return_value = Mock(returncode=0)
        path = Path("test.dig")
        result = server.render_svg(path, 10)

        mock_run.assert_called_once()
        command = mock_run.call_args[0][0]
        self.assertEqual(command[-4:], ["-dig", "test.dig", "-svg", "test.dig.svg"])
        self.assertEqual(result["svg_path"], "test.dig.svg")
        self.assertEqual(result["command"], command)

    @patch("subprocess.run")
    @patch("digital_mcp_server._jar")
    @patch("digital_mcp_server._java")
    def test_render_svg_timeout(self, mock_java, mock_jar, mock_run):
        mock_java.return_value = "java"
        mock_jar.return_value = Path("Digital.jar")
        mock_run.side_effect = subprocess.TimeoutExpired(cmd="dummy", timeout=10)
        path = Path("test.dig")

        with self.assertRaises(server.ToolError) as context:
            server.render_svg(path, 10)

        self.assertIn("Digital SVG export timed out after 10s", str(context.exception))

    @patch("subprocess.run")
    @patch("digital_mcp_server._jar")
    @patch("digital_mcp_server._java")
    def test_render_svg_failure(self, mock_java, mock_jar, mock_run):
        mock_java.return_value = "java"
        mock_jar.return_value = Path("Digital.jar")
        mock_run.return_value = Mock(returncode=1, stdout="Error info\n", stderr="More info")
        path = Path("test.dig")

        with self.assertRaises(server.ToolError) as context:
            server.render_svg(path, 10)

        self.assertIn("Error info", str(context.exception))
        self.assertIn("More info", str(context.exception))

    @patch("digital_mcp_server._jar", return_value=Path("mocked.jar"))
    @patch("digital_mcp_server._java", return_value="mocked-java")
    @patch("subprocess.run")
    def test_run_tests(self, mock_run, mock_java, mock_jar):
        mock_run.return_value = subprocess.CompletedProcess(
            args=["java", "CLI", "test"],
            returncode=0,
            stdout="1 passed, 0 failed\n",
            stderr=""
        )

        result = server.run_tests(Path("dummy.dig"), timeout=10, verbose=True)
        self.assertTrue(result["passed"])
        self.assertEqual(result["exit_code"], 0)
        self.assertEqual(result["output"], "1 passed, 0 failed")
        mock_run.assert_called_once()

        mock_run.reset_mock()
        mock_run.side_effect = subprocess.TimeoutExpired(cmd=["java", "CLI", "test"], timeout=10)

        with self.assertRaises(server.ToolError) as context:
            server.run_tests(Path("dummy.dig"), timeout=10, verbose=True)

        self.assertIn("Digital test timed out after 10s", str(context.exception))


if __name__ == "__main__":
    unittest.main()
