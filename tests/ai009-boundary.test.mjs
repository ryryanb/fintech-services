import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { test } from 'node:test';

const env = { ...process.env };
for (const prefix of ['AUTH', 'CUSTOMER', 'ACCOUNT', 'TRANSACTION', 'PAYMENT', 'AI']) {
  env[prefix + '_DB_USERNAME'] ||= 'ci_user';
  env[prefix + '_DB_PASSWORD'] ||= 'ci_password';
}
const config = JSON.parse(execFileSync('docker', ['compose', 'config', '--format', 'json'], {
  env, encoding: 'utf8',
}));
const services = config.services;
const networks = service => Object.keys(services[service].networks ?? {});

test('AI Platform and AI database cannot directly join the financial-services network', () => {
  assert.deepEqual(networks('ai-platform'), ['ai-private-network']);
  assert.deepEqual(networks('ai-db'), ['ai-private-network']);
  assert.deepEqual(networks('ai-financial-read-gateway').sort(),
    ['ai-private-network', 'fintech-network'].sort());
  for (const service of ['transaction-service', 'account-service', 'payment-service',
                         'transaction-db', 'account-db', 'payment-db']) {
    assert.deepEqual(networks(service), ['fintech-network']);
  }
});

test('AI financial context uses only the internal read-only gateway', () => {
  assert.equal(services['ai-platform'].environment.FINTECH_TRANSACTION_BASE_URL,
    'http://ai-financial-read-gateway:8080');
  const gateway = services['ai-financial-read-gateway'];
  assert.equal(gateway.ports?.length ?? 0, 0);
  assert.equal(services['ai-platform'].environment.SPRING_DATASOURCE_URL.includes('ai-db:5432'), true);
  assert.equal((gateway.depends_on ?? {})['transaction-service']?.condition, 'service_started');
});

test('financial HTTP and database host ports bind only to loopback', () => {
  for (const service of ['transaction-service', 'account-service', 'payment-service',
                         'transaction-db', 'account-db', 'payment-db']) {
    for (const port of services[service].ports ?? []) {
      assert.equal(port.host_ip, '127.0.0.1', service + ' must not be reachable via host gateway');
    }
  }
});

test('read gateway permits exactly the context endpoint and GET method', () => {
  const nginx = readFileSync('infra/ai-financial-read-gateway.conf', 'utf8');
  assert.match(nginx, /location\s*=\s*\/transactions\/ai-context\s*\{/);
  assert.match(nginx, /if\s*\(\$request_method\s*!=\s*GET\)\s*\{\s*return\s+405;/);
  assert.match(nginx, /proxy_pass\s+http:\/\/transaction-service:8087;/);
  assert.match(nginx, /location\s+\/\s*\{\s*return\s+403;/);
  assert.doesNotMatch(nginx, /\b(?:POST|PUT|PATCH|DELETE)\s+http:/);
});
