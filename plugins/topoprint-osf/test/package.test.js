'use strict';

const { test } = require('node:test');
const assert = require('node:assert');
const { execFileSync } = require('node:child_process');
const path = require('node:path');

const pluginDir = path.join(__dirname, '..');

test('OSF file entries use a subtype accepted by the OsmAnd importer', () => {
	const itemsJson = execFileSync('unzip', ['-p', 'topoprint.osf', 'items.json'], {
		cwd: pluginDir,
		encoding: 'utf8'
	});
	const items = JSON.parse(itemsJson).items;
	const fileEntries = items.filter(item => item.type === 'FILE')
		.map(item => ({ file: item.file, subtype: item.subtype }));

	assert.deepEqual(fileEntries, [
		{ file: 'extensions/topoprint', subtype: 'other' },
		{ file: 'plugins/topoprint', subtype: 'other' }
	]);
});
