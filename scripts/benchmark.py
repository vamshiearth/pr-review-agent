#!/usr/bin/env python3
"""Exercise the packaged service against loopback GitHub and a disposable Postgres.

By default the model is also local. Only --live sends synthetic prompts to the
configured provider. Each stdout line is one JSON result. Logs go to stderr.
"""
import argparse
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import socket
import statistics
import subprocess as sp
import sys
import tempfile
import threading
import time
from contextlib import contextmanager, ExitStack
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.error import URLError
from urllib.request import build_opener, ProxyHandler, Request

ROOT = Path(__file__).resolve().parents[1]
HOST = '127.0.0.1'
LOCAL = build_opener(ProxyHandler({}))


def port():
    with socket.socket() as sock:
        sock.bind((HOST, 0))
        return sock.getsockname()[1]


def fixture(n):
    return ''.join(f'''diff --git a/src/F{i}.java b/src/F{i}.java
--- /dev/null
+++ b/src/F{i}.java
@@ -0,0 +1,3 @@
+public class F{i} {{
+  public int count(String input) {{ return input.length(); }}
+}}
''' for i in range(1, n + 1))


class Stub(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, data, code=200):
        plain = isinstance(data, str)
        body = (data if plain else json.dumps(data)).encode()
        self.send_response(code)
        self.send_header('Content-Type', 'text/plain' if plain else 'application/json')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if '/contents/' in self.path:
            return self.reply({}, 404)
        if '/pulls/' in self.path:
            return self.reply(self.server.diff)
        self.reply({}, 404)

    def read_body(self):
        if self.headers.get('Transfer-Encoding', '').lower() != 'chunked':
            return self.rfile.read(int(self.headers.get('Content-Length', 0)))
        body = bytearray()
        while True:
            size = int(self.rfile.readline().split(b';')[0].strip(), 16)
            if size == 0:
                self.rfile.readline()
                return bytes(body)
            body.extend(self.rfile.read(size))
            self.rfile.read(2)

    def do_POST(self):
        body = self.read_body()
        if self.path.endswith('/access_tokens'):
            return self.reply({'token': 'local-fixture', 'expires_at': '2099-01-01T00:00:00Z'})
        if self.path.endswith('/reviews'):
            with self.server.lock:
                self.server.posts.append((time.monotonic(), json.loads(body)))
            return self.reply({'id': 123})
        if self.path.endswith('/chat/completions'):
            prompt = json.loads(body)['messages'][0]['content']
            name = re.search(r'Diff for src/F(\d+)\.java:', prompt).group(1)
            with self.server.lock:
                calls = self.server.calls
                calls[name] = calls.get(name, 0) + 1
                attempt = calls[name]
            time.sleep(self.server.delay)
            content = json.dumps([{'line': 2, 'severity': 'WARNING', 'category': 'NULL_SAFETY',
                                   'message': 'Check input for null.'}])
            if self.server.faults:
                if name == '1' and attempt == 1:
                    return self.reply({'error': 'temporary'}, 429)
                if name == '2':
                    content = 'invalid JSON'
                if name == '3':
                    return self.reply({'error': 'denied'}, 403)
            return self.reply({'choices': [{'message': {'content': content}, 'finish_reason': 'stop'}]})
        self.reply({}, 404)


@contextmanager
def postgres(tmp):
    db_port = port()
    data = tmp / 'db'
    password = secrets.token_hex(24)
    (tmp / 'pw').write_text(password + '\n')
    sp.run(['initdb', '-D', data, '-U', 'bench', '--no-locale', '--encoding=UTF8',
            '--auth=scram-sha-256', '--pwfile', tmp / 'pw'], check=True, stdout=sp.DEVNULL)
    ctl = ['pg_ctl', '-D', data, '-s', '-w']
    sp.run(ctl + ['-l', tmp / 'postgres.log', '-o',
                  f"-c unix_socket_directories='' -c listen_addresses='{HOST}' -p {db_port}", 'start'], check=True)
    try:
        yield {'DATABASE_URL': f'jdbc:postgresql://{HOST}:{db_port}/postgres',
               'DATABASE_USERNAME': 'bench', 'DATABASE_PASSWORD': password}
    finally:
        sp.run(ctl + ['-m', 'fast', 'stop'], check=True)


@contextmanager
def backend(jar, tmp, db, stub, args):
    app_port = port()
    url = f'http://{HOST}:{app_port}'
    mock = f'http://{HOST}:{stub.server_port}'
    secret = secrets.token_hex(24)
    pem = sp.check_output(['openssl', 'genpkey', '-algorithm', 'RSA',
                           '-pkeyopt', 'rsa_keygen_bits:2048'], stderr=sp.DEVNULL, text=True)
    env = dict(db, PATH=os.environ['PATH'], HOME=str(tmp), PORT=str(app_port),
               SERVER_ADDRESS=HOST, GITHUB_APP_ID='42', GITHUB_APP_PRIVATE_KEY_PEM=pem,
               GITHUB_API_BASE=mock, GITHUB_WEBHOOK_SECRET=secret, DASHBOARD_OWNER_LOGIN='bench',
               LLM_MAX_CONCURRENCY=str(args.workers), LLM_REQUESTS_PER_MINUTE='60000',
               LLM_API_KEY='fixture-only', LLM_BASE_URL=mock + '/v1', LLM_MODEL='stub',
               LLM_INITIAL_BACKOFF_MS='10', LLM_MAX_BACKOFF_MS='50', LLM_MAX_RETRIES='2')
    if args.live:
        for k in ['LLM_API_KEY', 'LLM_BASE_URL', 'LLM_MODEL', 'LLM_REQUESTS_PER_MINUTE']:
            env[k] = os.environ[k]
        env.update(LLM_INITIAL_BACKOFF_MS='1000', LLM_MAX_BACKOFF_MS='30000')
    log = tmp / 'spring.log'
    with log.open('w') as out:
        proc = sp.Popen(['java', '-jar', jar], cwd=tmp, env=env, stdout=out, stderr=sp.STDOUT)
        try:
            for _ in range(240):
                if proc.poll() is not None:
                    break
                try:
                    with LOCAL.open(url + '/api/health', timeout=1) as res:
                        if json.load(res)['status'] == 'ok':
                            break
                except URLError:
                    time.sleep(.25)
            else:
                raise TimeoutError('Benchmark backend did not become ready')
            if proc.poll() is not None:
                if not args.live:
                    print(log.read_text()[-2500:], file=sys.stderr)
                raise RuntimeError('Benchmark backend exited at startup')
            yield url, secret
        finally:
            proc.terminate()
            try:
                proc.wait(10)
            except sp.TimeoutExpired:
                proc.kill()
                proc.wait()


def run(app, server, pr, size, args, faults=False):
    url, secret = app
    server.diff = fixture(size)
    server.faults, server.calls, server.posts = faults, {}, []
    account = {'login': 'bench', 'type': 'User'}
    # The fault test also exercises an ID-only installation payload.
    installation = {'id': 123} if faults else {'id': 123, 'account': account}
    payload = {'action': 'opened', 'installation': installation,
               'repository': {'id': 2, 'full_name': 'bench/fixture', 'owner': account},
               'pull_request': {'number': pr, 'title': f'{size} files', 'user': account,
                                'head': {'sha': 'a'*40}, 'base': {'ref': 'main'}}}
    body = json.dumps(payload).encode()
    signature = hmac.new(secret.encode(), body, 'sha256').hexdigest()
    request = Request(url + '/webhooks/github', body, {
        'Content-Type': 'application/json', 'X-Hub-Signature-256': 'sha256=' + signature,
        'X-GitHub-Event': 'pull_request', 'X-GitHub-Delivery': f'bench-{pr}'})
    start = time.monotonic()
    with LOCAL.open(request, timeout=10) as response:
        if response.status != 202:
            raise RuntimeError('Webhook not accepted')
    deadline = start + (3600 if args.live else 120)
    while time.monotonic() < deadline:
        time.sleep(.1 if not args.live else 1)
        with LOCAL.open(url + '/api/reviews', timeout=10) as res:
            review = next((r for r in json.load(res) if r['prNumber'] == pr), None)
        if review and review['status'] in ('DONE', 'FAILED'):
            break
    else:
        raise TimeoutError(f'No completed job for benchmark {pr}')
    if review['status'] != 'DONE' or len(server.posts) != 1:
        raise RuntimeError('Expected exactly one successful post for each job')
    posted, summary = server.posts[0]
    coverage = review.get('coverage')
    if faults:
        if (review['scoringMode'] != 'MIXED' or coverage['llmFiles'] != 1
                or coverage['fallbackFiles'] != 2 or coverage['retries'] != 1
                or review['trace']['files'][1]['failure'] != 'INVALID_RESPONSE'
                or review['trace']['files'][2]['httpStatus'] != 403 or '1/3 files (33%)' not in summary['body']):
            raise AssertionError('Mixed outcome or provider errors were not recorded correctly')
    elif not args.live:
        paths = [c['path'] for c in summary.get('comments', [])]
        if (paths != [f'src/F{i}.java' for i in range(1, size+1)] or
                not all(c['line'] == 2 and 'Check input for null.' in c['body'] for c in summary['comments']) or
                server.calls != {str(i): 1 for i in range(1, size+1)} or
                (coverage and (coverage['percent'] != 100 or coverage['reviewedFiles'] != size))):
            raise AssertionError('Incomplete, duplicate, or out-of-order synthetic output')
    errors = [{'file': f['path'], 'reason': f['failure'], 'status': f['httpStatus']}
              for f in (review.get('trace') or {}).get('files', []) if f['failure']]
    return {'files': size, 'sha256': hashlib.sha256(server.diff.encode()).hexdigest(),
            'elapsedMs': round(1000*(posted-start), 1), 'mode': review['scoringMode'],
            'coverage': coverage, 'fallbacks': errors, 'timingsMs': (review.get('trace') or {}).get('timingsMs'),
            'provider': 'live' if args.live else 'simulated', 'github': 'loopback',
            'delayMs': None if args.live else args.delay_ms,
            'workerLimit': args.workers if coverage else None,
            'model': os.environ['LLM_MODEL'] if args.live else 'stub'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, default=ROOT / 'backend/target/pr-review-agent-0.1.0.jar')
    parser.add_argument('--files', type=int, nargs='+')
    parser.add_argument('--runs', type=int)
    parser.add_argument('--workers', type=int, choices=range(1, 9), default=2)
    parser.add_argument('--delay-ms', type=int, default=100)
    parser.add_argument('--live', action='store_true', help='Use real provider quota on synthetic diffs')
    parser.add_argument('--check-fallback', action='store_true', help='Also verify 429, malformed JSON and 403')
    args = parser.parse_args()
    if args.runs is None:
        args.runs = 1 if args.live else 3
    if args.files is None:
        args.files = [1] if args.live else [1, 5, 18]
    if min(args.files) < 1 or max(args.files) > 50 or args.runs < 1 or args.delay_ms < 0:
        parser.error('Choose 1–50 files, positive runs and a nonnegative delay')
    if args.live:
        if args.check_fallback:
            parser.error('Fault injection is local only')
        if not all(os.getenv(key) for key in ['LLM_BASE_URL', 'LLM_MODEL', 'LLM_API_KEY', 'LLM_REQUESTS_PER_MINUTE']):
            parser.error('Explicitly set LLM_BASE_URL, LLM_MODEL, LLM_API_KEY and LLM_REQUESTS_PER_MINUTE')
        if not os.environ['LLM_BASE_URL'].startswith('https://'):
            parser.error('Live mode requires an HTTPS provider')
    jar = args.jar.resolve(strict=True)
    with ExitStack() as stack:
        tmp = Path(stack.enter_context(tempfile.TemporaryDirectory()))
        db = stack.enter_context(postgres(tmp))
        server = stack.enter_context(ThreadingHTTPServer((HOST, 0), Stub))
        server.lock = threading.Lock()
        server.delay = args.delay_ms / 1000
        threading.Thread(target=server.serve_forever, daemon=True).start()
        stack.callback(server.shutdown)
        app = stack.enter_context(backend(jar, tmp, db, server, args))
        if not args.live:
            run(app, server, 1, 1, args)  # Warm JVM and database without spending provider quota.
        pr = 2
        for size in args.files:
            values = []
            for trial in range(1, args.runs + 1):
                row = run(app, server, pr, size, args)
                pr += 1
                print(json.dumps(dict(row, trial=trial)), flush=True)
                if args.live and (not row['coverage'] or row['coverage']['llmFiles'] != size):
                    raise RuntimeError('Incomplete model coverage. Stopping before spending more quota.')
                values.append(row['elapsedMs'])
            print(f'{size} file(s), {len(values)} runs, median {statistics.median(values)} ms', file=sys.stderr)
        if args.check_fallback:
            run(app, server, pr, 3, args, faults=True)
            print('Mixed review and recovery checks passed', file=sys.stderr)


if __name__ == '__main__':
    main()
