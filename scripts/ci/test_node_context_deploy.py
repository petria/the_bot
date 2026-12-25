"""Exercise the context-secret shell configuration used by the deployment workflow."""

import os
from pathlib import Path
import subprocess
import tempfile
import textwrap
import unittest

WORKFLOW = Path(__file__).resolve().parents[2] / ".github/workflows/ci.yml"
SCRIPT = WORKFLOW.read_text()
RESOLVE = textwrap.dedent(SCRIPT[
    SCRIPT.index('            HOKAN_NODE_CONTEXT_SECRET="${CI_'):
    SCRIPT.index("            DEFAULT_HERMES_CHAT_PORT=")
])
WRITE_ENV = textwrap.dedent(SCRIPT[
    SCRIPT.index('            touch .env'):
    SCRIPT.index('            mkdir -p "$HOKAN_DATA_DIR/runtime"')
])


class NodeContextDeployTest(unittest.TestCase):
    def deploy(self, directory, ci_secret=""):
        script = textwrap.dedent("""\
            set -e
            CI_HOKAN_NODE_CONTEXT_SECRET="$1"
            if [ -f .env ]; then
              set -a
              . ./.env
              set +a
            fi
        """) + RESOLVE + WRITE_ENV
        env = os.environ.copy()
        env.pop("HOKAN_NODE_CONTEXT_SECRET", None)
        result = subprocess.run(
            ["bash", "-c", script, "deploy-test", ci_secret],
            cwd=directory, env=env, capture_output=True, text=True, check=True,
        )
        self.assertEqual(result.stdout, "")
        self.assertEqual(result.stderr, "")
        path = Path(directory) / ".env"
        self.assertEqual(path.stat().st_mode & 0o777, 0o600)
        values = dict(line.split("=", 1) for line in path.read_text().splitlines())
        return values["HOKAN_NODE_CONTEXT_SECRET"]

    def test_first_deployment_generates_and_preserves_secret(self):
        with tempfile.TemporaryDirectory() as directory:
            generated = self.deploy(directory)
            self.assertRegex(generated, r"^[0-9a-f]{64}$")
            self.assertEqual(self.deploy(directory), generated)

    def test_empty_saved_secret_is_repaired(self):
        with tempfile.TemporaryDirectory() as directory:
            (Path(directory) / ".env").write_text("HOKAN_NODE_CONTEXT_SECRET=\n")
            self.assertRegex(self.deploy(directory), r"^[0-9a-f]{64}$")

    def test_existing_secret_is_preserved(self):
        with tempfile.TemporaryDirectory() as directory:
            (Path(directory) / ".env").write_text("HOKAN_NODE_CONTEXT_SECRET=existing-secret\n")
            self.assertEqual(self.deploy(directory), "existing-secret")

    def test_github_secret_overrides_saved_value_and_persists(self):
        with tempfile.TemporaryDirectory() as directory:
            (Path(directory) / ".env").write_text("HOKAN_NODE_CONTEXT_SECRET=existing-secret\n")
            self.assertEqual(self.deploy(directory, "github-secret"), "github-secret")
            self.assertEqual(self.deploy(directory), "github-secret")

    def test_engine_configuration_is_reconciled_without_image_change(self):
        start = SCRIPT.index('            if [ "$ENGINE_CHANGED" = "true" ]; then\n              docker compose')
        end = SCRIPT.index('            if [ "$IO_CHANGED"', start)
        reconcile = textwrap.dedent(SCRIPT[start:end])
        script = """\
set -e
ENGINE_CHANGED=false
COMPOSE_PROJECT_NAME=test
COMPOSE_ARGS='-f docker-compose.yml'
THE_BOT_ENGINE_CONTAINER_NAME=bot-test-engine
docker() { printf '%s\\n' "$*"; }
""" + reconcile
        result = subprocess.run(["bash", "-c", script], capture_output=True, text=True, check=True)
        self.assertIn("up -d bot-engine", result.stdout)
        self.assertIn('exec bot-test-engine sh -c test -n "$HOKAN_NODE_CONTEXT_SECRET"', result.stdout)
        self.assertNotIn("pull bot-engine", result.stdout)


if __name__ == "__main__":
    unittest.main()
