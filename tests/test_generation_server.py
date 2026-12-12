"""No cloud calls or API key: test billing boundaries and USB authentication."""
import base64
import concurrent.futures
import json
from pathlib import Path
import socket
import sys
import tempfile
import threading
import time
import unittest
from unittest.mock import patch
import urllib.error
import urllib.request

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "server"))
from generation_server import Gateway, Jobs, Problem, http_server

PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=")


def payload(job="job-1", owner="001"):
    return {"id": job, "owner": owner, "activityId": "activity-1", "ideaId": "idea-1",
            "kind": "outfit", "prompt": "草莓围巾和翅膀", "modelPreference": "auto",
            "images": ["data:image/png;base64," + base64.b64encode(PNG).decode()]}


class ServerTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.calls = []

        def gateway(model, request):
            self.calls.append((model, request))
            return PNG

        self.jobs = Jobs(Path(self.temp.name), "lite", "four", {"lite": 1, "four": 2}, gateway)

    def tearDown(self):
        self.jobs.close()
        self.temp.cleanup()

    def done(self, job):
        for _ in range(200):
            result = self.jobs.get(job)
            if result["status"] not in ("running", "queued"):
                return result
            time.sleep(.005)
        self.fail("job did not complete")

    def test_priority_caps_and_idempotent_recovery(self):
        with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
            results = list(pool.map(lambda _: self.jobs.submit(payload()), range(6)))
        self.assertTrue(all(result["id"] == "job-1" for result in results))
        self.assertEqual(self.done("job-1")["status"], "succeeded")
        self.jobs.submit(payload("job-2", "002"))
        self.done("job-2")
        self.assertEqual([model for model, _ in self.calls], ["lite", "four"])
        self.assertEqual(self.jobs.get("job-1")["owner"], "001")
        self.assertEqual(self.jobs.image("job-1"), PNG)
        self.jobs.submit(payload("job-3")); self.done("job-3")
        with self.assertRaises(Problem) as error:
            self.jobs.submit(payload("job-4"))
        self.assertEqual(error.exception.status, 409)
        self.assertEqual(len(self.calls), 3)
        with self.jobs.lock:
            self.assertIsNone(self.jobs.db.execute("SELECT payload FROM jobs WHERE id='job-1'").fetchone()[0])

    def test_changed_input_same_id_is_rejected(self):
        self.jobs.submit(payload()); self.done("job-1")
        modified = payload(); modified["prompt"] = "不同创意"
        with self.assertRaises(Problem) as error:
            self.jobs.submit(modified)
        self.assertEqual(error.exception.status, 409)
        self.assertEqual(len(self.calls), 1)

    def test_transport_unknown_never_retries_or_switches(self):
        def interrupted(model, request):
            self.calls.append(model)
            raise socket.timeout("may have been billed")
        self.jobs.gateway = interrupted
        self.jobs.submit(payload())
        self.assertEqual(self.done("job-1")["status"], "unknown")
        self.jobs.submit(payload())
        self.assertEqual(self.calls, ["lite"])
        self.assertEqual(self.jobs.usage()[0]["remaining"], 0)

    def test_rejected_generation_is_not_automatically_retried(self):
        def rejected(model, request):
            self.calls.append(model)
            raise Problem(502, "模型权限不足")
        self.jobs.gateway = rejected
        self.jobs.submit(payload())
        self.assertEqual(self.done("job-1")["status"], "failed")
        self.assertEqual(self.calls, ["lite"])

    def test_invalid_inputs_do_not_consume_quota(self):
        cases = []
        for key, value in (("images", ["http://127.0.0.1/private"]), ("owner", "../001"),
                           ("prompt", ""), ("kind", "arbitrary"), ("images", ["data:image/png;base64,!"])):
            value_payload = payload(); value_payload[key] = value; cases.append(value_payload)
        for value_payload in cases:
            with self.assertRaises(Problem): self.jobs.submit(value_payload)
        self.assertEqual(self.jobs.usage()[0]["submitted"], 0)

    def test_restart_marks_running_unknown_and_preserves_results(self):
        self.jobs.submit(payload()); self.done("job-1")
        with self.jobs.lock:
            self.jobs.db.execute("INSERT INTO jobs(id,digest,owner,model,status,payload,created) VALUES(?,?,?,?,?,?,?)",
                                 ("interrupted", "digest", "002", "four", "running", "{}", 0))
            self.jobs.db.commit()
        self.jobs.close()
        self.jobs = Jobs(Path(self.temp.name), "lite", "four", {"lite": 1, "four": 2}, lambda *_: self.fail("must not resend"))
        self.assertEqual(self.jobs.get("interrupted")["status"], "unknown")
        self.assertEqual(self.jobs.image("job-1"), PNG)

    def test_http_auth_and_private_results(self):
        server = http_server(self.jobs, 0)
        thread = threading.Thread(target=server.serve_forever, daemon=True); thread.start()
        base = "http://127.0.0.1:" + str(server.server_address[1])
        try:
            with self.assertRaises(urllib.error.HTTPError) as error:
                urllib.request.urlopen(base + "/v1/status")
            self.assertEqual(error.exception.code, 401)
            request = urllib.request.Request(base + "/v1/jobs", json.dumps(payload()).encode(),
                                              {"Authorization": "Bearer " + self.jobs.token})
            with urllib.request.urlopen(request) as response:
                self.assertEqual(response.status, 202)
            self.done("job-1")
            request = urllib.request.Request(base + "/v1/jobs/job-1/image", headers={"Authorization": "Bearer " + self.jobs.token})
            with urllib.request.urlopen(request) as response:
                self.assertEqual(response.read(), PNG)
                self.assertEqual(response.headers["Cache-Control"], "no-store")
            with self.assertRaises(urllib.error.HTTPError) as error:
                urllib.request.urlopen(base + "/v1/jobs/job-1/image")
            self.assertEqual(error.exception.code, 401)
        finally:
            server.shutdown(); server.server_close(); thread.join()

    def test_provider_request_uses_one_image_output_and_server_key_only(self):
        class Response:
            def __enter__(self): return self
            def __exit__(self, *_): pass
            def read(self, _): return json.dumps({"data": [{"b64_json": base64.b64encode(PNG).decode()}]}).encode()
        with patch("generation_server.urllib.request.urlopen", return_value=Response()) as call:
            self.assertEqual(Gateway("test-key-never-in-client")("lite", payload()), PNG)
            request = call.call_args[0][0]
            body = json.loads(request.data)
            self.assertEqual(body["response_format"], "b64_json")
            self.assertEqual(body["sequential_image_generation"], "disabled")
            self.assertEqual(body["size"], "2K")
            self.assertTrue(body["watermark"])
            self.assertNotIn("test-key-never-in-client", request.data.decode())
            self.assertEqual(request.headers["Authorization"], "Bearer test-key-never-in-client")


if __name__ == "__main__":
    unittest.main()
