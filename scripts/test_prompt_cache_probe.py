import json
import os
import pathlib
import subprocess
import sys
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import prompt_cache_probe as probe  # noqa: E402


class StubHandler(BaseHTTPRequestHandler):
    usage = None
    seen_key = None

    def do_POST(self):  # noqa: N802
        length = int(self.headers.get("content-length", "0"))
        self.rfile.read(length)
        StubHandler.seen_key = self.headers.get("authorization") or self.headers.get("x-api-key")
        body = json.dumps({"usage": StubHandler.usage}).encode()
        self.send_response(200)
        self.send_header("content-type", "application/json")
        self.send_header("content-length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *args):  # 静默
        pass


class ProbeTest(unittest.TestCase):
    def serve(self, usage):
        StubHandler.usage = usage
        server = HTTPServer(("127.0.0.1", 0), StubHandler)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.shutdown)
        return f"http://127.0.0.1:{server.server_address[1]}"

    def test_openai_usage_is_parsed_without_zeroing_missing_fields(self):
        parsed = probe.parse_usage("openai", '{"usage":{"prompt_tokens":100,"prompt_tokens_details":{"cached_tokens":60}}}')
        self.assertEqual((100, 60), (parsed["inputTokens"], parsed["cachedTokens"]))
        missing = probe.parse_usage("openai", '{"usage":{"prompt_tokens":100}}')
        self.assertIsNone(missing["cachedTokens"], "缺失字段必须是 null，不能当 0")
        explicit = probe.parse_usage("openai", '{"usage":{"prompt_tokens":100,"prompt_tokens_details":{"cached_tokens":0}}}')
        self.assertEqual(0, explicit["cachedTokens"])

    def test_hit_rate_and_cost(self):
        usage = {"inputTokens": 1000, "cachedTokens": 600}
        self.assertAlmostEqual(0.6, probe.hit_rate(usage))
        self.assertIsNone(probe.hit_rate({"inputTokens": 1000}))
        self.assertAlmostEqual((400 * 0.4 + 600 * 0.1) / 1e6, probe.estimate_cost(usage, (0.4, 0.1)))

    def test_prefix_diff_finds_first_divergence(self):
        left = probe.build_messages(probe.QUESTION, probe.MEMORY_ON)
        right = probe.build_messages("换个问题", probe.MEMORY_ON)
        count, offset = probe.common_prefix(left, right)
        self.assertEqual(7, count)  # system + 6 条历史一致
        self.assertEqual(0, offset)

    def test_anthropic_fields(self):
        parsed = probe.parse_usage("anthropic", '{"usage":{"input_tokens":200,"cache_read_input_tokens":150,"cache_creation_input_tokens":20}}')
        self.assertEqual(150, parsed["cachedTokens"])
        self.assertEqual(20, parsed["cacheWriteTokens"])

    def test_probe_measures_real_endpoint_and_keeps_key_out_of_output(self):
        base = self.serve({"prompt_tokens": 900, "prompt_tokens_details": {"cached_tokens": 720}})
        with tempfile.TemporaryDirectory() as directory:
            key_file = pathlib.Path(directory) / "key"
            key_file.write_text("sk-secret-value", encoding="utf-8")
            key_file.chmod(0o600)
            out = pathlib.Path(directory) / "out.json"
            transport = probe.Transport("openai", base, key_file.read_text().strip(), "stub-model")
            rows = [probe.run_scenario(transport, {"id": "memory-on", "kind": "turns", "memory": True, "turns": 2, "note": ""}, (0.4, 0.1))]
            payload = json.dumps({"scenarios": rows}, ensure_ascii=False)
            self.assertNotIn("sk-secret-value", payload)
            self.assertEqual("Bearer sk-secret-value", StubHandler.seen_key, "stub 应收到凭据，但工具输出不得包含它")
            self.assertNotIn("sk-secret-value", json.dumps({"requests": rows[0]["requests"]}, ensure_ascii=False))
            second = rows[0]["requests"][1]
            self.assertGreaterEqual(second["prefixReusedMessages"], 7)
            self.assertAlmostEqual(0.8, second["hitRate"])
            self.assertIsNotNone(second["costUsd"])

    def test_linux_unmeasured_path_writes_no_numbers(self):
        with tempfile.TemporaryDirectory() as directory:
            out = pathlib.Path(directory) / "out.json"
            environment = {k: v for k, v in os.environ.items() if "CACHE_PROBE" not in k}
            result = subprocess.run(
                [sys.executable, "scripts/prompt_cache_probe.py", "--provider", "openai", "--model", "x", "--out", str(out)],
                cwd=pathlib.Path(__file__).resolve().parent.parent, env=environment, capture_output=True, text=True,
            )
            self.assertEqual(3, result.returncode)
            self.assertIn("unmeasured", out.read_text(encoding="utf-8"))
            self.assertNotIn("inputTokens", out.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
