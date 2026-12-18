'use strict';
/**
 * Per-sheet asynchronous export flow. A sheet owns its PNG request and every
 * action verifies that the sheet is still current after each asynchronous
 * boundary, so an old completion cannot affect a newer generation.
 *
 * Exposed as window.TopoPrintSheetExport in the WebView; module.exports for Node.
 */
(function (root) {
	function staleError() {
		var error = new Error('The sheet changed; the operation was cancelled.');
		error.stale = true;
		return error;
	}

	function create(actions) {
		function ensurePng(target) {
			if (!actions.isCurrent(target)) return Promise.reject(staleError());
			if (target.png) return Promise.resolve(target.png);
			if (target.pngPromise) return target.pngPromise;

			actions.setProgress('Converting the sheet to PNG…', 0.4);
			var request;
			try {
				request = actions.rasterize(target);
			} catch (error) {
				actions.setProgress('');
				throw error;
			}
			target.pngPromise = Promise.resolve(request).then(function (result) {
				target.pngPromise = null;
				if (!actions.isCurrent(target)) throw staleError();
				target.png = result;
				actions.setProgress('');
				return result;
			}, function (error) {
				target.pngPromise = null;
				if (!actions.isCurrent(target)) throw staleError();
				actions.setProgress('');
				throw error;
			});
			return target.pngPromise;
		}

		function run(action, target) {
			if (!target || !actions.isCurrent(target)) return Promise.resolve();
			return ensurePng(target).then(function (png) {
				if (!actions.isCurrent(target)) throw staleError();
				if (action === 'save') return actions.saveFile(target, png);
				if (action === 'share') return actions.share(target, png);
				return actions.viewImage(target, png);
			}).then(function (result) {
				if (!actions.isCurrent(target)) throw staleError();
				return result;
			}).catch(function (error) {
				if (error.stale || !actions.isCurrent(target)) return undefined;
				actions.onError(action, error);
				return undefined;
			});
		}

		return {
			ensurePng: ensurePng,
			save: function (target) { return run('save', target); },
			share: function (target) { return run('share', target); },
			view: function (target) { return run('view', target); }
		};
	}

	function pad(value, width) {
		var text = String(value);
		while (text.length < width) text = '0' + text;
		return text;
	}

	function outputTimestamp(date) {
		var d = date || new Date();
		return String(d.getFullYear()) + pad(d.getMonth() + 1, 2) + pad(d.getDate(), 2)
			+ '_' + pad(d.getHours(), 2) + pad(d.getMinutes(), 2) + pad(d.getSeconds(), 2);
	}

	function safeFileLabel(label, fallback) {
		var value = String(label == null ? '' : label).trim()
			.replace(/[\\/:*?"<>|\u0000-\u001f\u007f]+/g, '_')
			.replace(/\s+/g, ' ')
			.replace(/\s*_\s*/g, '_')
			.replace(/_+/g, '_')
			.replace(/^[._ ]+|[._ ]+$/g, '');
		return value || fallback || 'map';
	}

	var api = { create: create, outputTimestamp: outputTimestamp, safeFileLabel: safeFileLabel };
	if (typeof module !== 'undefined' && module.exports) {
		module.exports = api;
	}
	root.TopoPrintSheetExport = api;
})(typeof window !== 'undefined' ? window : globalThis);
