'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.join(__dirname, '..');

test('firestore.rules denies client access to rate_limits and preserves devices schema', () => {
  const rules = fs.readFileSync(path.join(ROOT, 'firestore.rules'), 'utf8');
  assert.match(rules, /match\s+\/rate_limits\/\{key\}\s*\{\s*allow\s+read,\s*write:\s*if\s+false;\s*\}/);
  assert.match(rules, /match\s+\/devices\/\{deviceId\}/);
  assert.match(rules, /areImmutableFieldsUnchanged\(\['ownerId',\s*'pairingCode'\]\)/);
  assert.match(rules, /match\s+\/\{document=\*\*\}\s*\{\s*allow\s+read,\s*write:\s*if\s+false;\s*\}/);
});

test('public/index.html has zero inline <style>, inline <script>, or style= attributes (SECURITY-04)', () => {
  const html = fs.readFileSync(path.join(ROOT, 'public', 'index.html'), 'utf8');
  assert.equal(/<style[\s>]/i.test(html), false, 'index.html must not contain <style>');
  assert.equal(/<script(?![^>]*\bsrc=)[^>]*>/i.test(html), false, 'index.html must not contain inline <script>');
  assert.equal(/\sstyle\s*=/i.test(html), false, 'index.html must not contain inline style= attributes');
  assert.match(html, /<link\s+rel="stylesheet"\s+href="\/styles\.css"/);
  assert.match(html, /<script\s+type="module"\s+src="\/app\.js"/);

  assert.equal(fs.existsSync(path.join(ROOT, 'public', 'styles.css')), true);
  assert.equal(fs.existsSync(path.join(ROOT, 'public', 'app.js')), true);
});
