(function() {
    'use strict';
    
    // ==================== Block Error Reporting Services ====================
    window.bugsnag = { 
        notify: function() {}, 
        leaveBreadcrumb: function() {},
        refresh: function() {},
        client: { notify: function() {} }
    };
    window.Bugsnag = window.bugsnag;
    window.Sentry = { 
        captureException: function() {}, 
        captureMessage: function() {},
        init: function() {}
    };
    window._bugsnag = window.bugsnag;
    window.__bugsnag = window.bugsnag;
    
    // ==================== Symbol Polyfill ====================
    if (typeof Symbol === 'undefined') {
        (function(global) {
            var idCounter = 0;
            function Symbol(description) {
                return '__symbol_' + (description || '') + '_' + (++idCounter);
            }
            Symbol.iterator = Symbol('iterator');
            Symbol.for = function(key) {
                return '__symbol_for_' + key;
            };
            Symbol.keyFor = function(sym) {
                if (typeof sym === 'string' && sym.indexOf('__symbol_for_') === 0) {
                    return sym.substring(13);
                }
                return undefined;
            };
            global.Symbol = Symbol;
        })(window);
    }
    
    // ==================== fetch Polyfill ====================
    if (typeof fetch === 'undefined') {
        (function(global) {
            global.fetch = function(url, options) {
                options = options || {};
                return new Promise(function(resolve, reject) {
                    var xhr = new XMLHttpRequest();
                    xhr.open(options.method || 'GET', url, true);
                    
                    if (options.headers) {
                        for (var key in options.headers) {
                            if (options.headers.hasOwnProperty(key)) {
                                xhr.setRequestHeader(key, options.headers[key]);
                            }
                        }
                    }
                    
                    xhr.onload = function() {
                        var response = {
                            ok: xhr.status >= 200 && xhr.status < 300,
                            status: xhr.status,
                            statusText: xhr.statusText,
                            headers: {
                                get: function(name) {
                                    return xhr.getResponseHeader(name);
                                }
                            },
                            json: function() {
                                return new Promise(function(res, rej) {
                                    try {
                                        res(JSON.parse(xhr.responseText));
                                    } catch (e) {
                                        rej(e);
                                    }
                                });
                            },
                            text: function() {
                                return Promise.resolve(xhr.responseText);
                            },
                            blob: function() {
                                return Promise.resolve(new Blob([xhr.response]));
                            }
                        };
                        resolve(response);
                    };
                    
                    xhr.onerror = function() {
                        reject(new TypeError('Network request failed'));
                    };
                    
                    xhr.ontimeout = function() {
                        reject(new TypeError('Network request timed out'));
                    };
                    
                    xhr.send(options.body || null);
                });
            };
        })(window);
    }
    
    // ==================== URLSearchParams Polyfill ====================
    if (typeof URLSearchParams === 'undefined') {
        (function(global) {
            global.URLSearchParams = function(queryString) {
                this.params = {};
                if (queryString) {
                    queryString = String(queryString).replace(/^\?/, '');
                    var pairs = queryString.split('&');
                    for (var i = 0; i < pairs.length; i++) {
                        var pair = pairs[i].split('=');
                        if (pair[0]) {
                            this.params[decodeURIComponent(pair[0])] = pair[1] ? decodeURIComponent(pair[1]) : '';
                        }
                    }
                }
            };
            URLSearchParams.prototype.get = function(key) {
                return this.params[key] || null;
            };
            URLSearchParams.prototype.has = function(key) {
                return key in this.params;
            };
            URLSearchParams.prototype.set = function(key, value) {
                this.params[key] = String(value);
            };
            URLSearchParams.prototype.delete = function(key) {
                delete this.params[key];
            };
            URLSearchParams.prototype.toString = function() {
                var result = [];
                for (var key in this.params) {
                    if (this.params.hasOwnProperty(key)) {
                        result.push(encodeURIComponent(key) + '=' + encodeURIComponent(this.params[key]));
                    }
                }
                return result.join('&');
            };
            URLSearchParams.prototype.forEach = function(callback) {
                for (var key in this.params) {
                    if (this.params.hasOwnProperty(key)) {
                        callback(this.params[key], key);
                    }
                }
            };
        })(window);
    }
    
    // ==================== IntersectionObserver Polyfill ====================
    if (typeof IntersectionObserver === 'undefined') {
        (function(global) {
            global.IntersectionObserver = function(callback, options) {
                this.callback = callback;
                this.options = options || {};
                this.elements = [];
            };
            IntersectionObserver.prototype.observe = function(element) {
                var self = this;
                var checkVisibility = function() {
                    var rect = element.getBoundingClientRect();
                    var visible = rect.top < window.innerHeight && rect.bottom > 0;
                    if (visible) {
                        self.callback([{ isIntersecting: true, target: element, boundingClientRect: rect }]);
                    }
                };
                window.addEventListener('scroll', checkVisibility);
                window.addEventListener('resize', checkVisibility);
                this.elements.push({ element: element, checker: checkVisibility });
                setTimeout(checkVisibility, 100);
            };
            IntersectionObserver.prototype.unobserve = function(element) {
                for (var i = 0; i < this.elements.length; i++) {
                    if (this.elements[i].element === element) {
                        window.removeEventListener('scroll', this.elements[i].checker);
                        window.removeEventListener('resize', this.elements[i].checker);
                        this.elements.splice(i, 1);
                        break;
                    }
                }
            };
            IntersectionObserver.prototype.disconnect = function() {
                for (var i = 0; i < this.elements.length; i++) {
                    window.removeEventListener('scroll', this.elements[i].checker);
                    window.removeEventListener('resize', this.elements[i].checker);
                }
                this.elements = [];
            };
        })(window);
    }
    
    // ==================== Element.closest Polyfill ====================
    if (!Element.prototype.closest) {
        Element.prototype.closest = function(selector) {
            var el = this;
            while (el) {
                if (el.matches && el.matches(selector)) {
                    return el;
                }
                el = el.parentElement;
            }
            return null;
        };
    }
    
    // ==================== Element.matches Polyfill ====================
    if (!Element.prototype.matches) {
        Element.prototype.matches = Element.prototype.msMatchesSelector || 
                                    Element.prototype.webkitMatchesSelector ||
                                    function(selector) {
            var matches = (this.document || this.ownerDocument).querySelectorAll(selector);
            var i = matches.length;
            while (--i >= 0 && matches.item(i) !== this) {}
            return i > -1;
        };
    }
    
    // ==================== Promise.prototype.finally Polyfill ====================
    if (!Promise.prototype.finally) {
        Promise.prototype.finally = function(callback) {
            var constructor = this.constructor;
            return this.then(function(value) {
                return constructor.resolve(callback()).then(function() {
                    return value;
                });
            }, function(reason) {
                return constructor.resolve(callback()).then(function() {
                    throw reason;
                });
            });
        };
    }
    
    // ==================== Array Iterator Polyfills ====================
    if (!Array.prototype.entries) {
        Array.prototype.entries = function() {
            var arr = this;
            var index = 0;
            return {
                next: function() {
                    if (index < arr.length) {
                        return { value: [index, arr[index++]], done: false };
                    }
                    return { value: undefined, done: true };
                }
            };
        };
    }
    
    if (!Array.prototype.keys) {
        Array.prototype.keys = function() {
            var arr = this;
            var index = 0;
            return {
                next: function() {
                    if (index < arr.length) {
                        return { value: index++, done: false };
                    }
                    return { value: undefined, done: true };
                }
            };
        };
    }
    
    if (!Array.prototype.values) {
        Array.prototype.values = function() {
            var arr = this;
            var index = 0;
            return {
                next: function() {
                    if (index < arr.length) {
                        return { value: arr[index++], done: false };
                    }
                    return { value: undefined, done: true };
                }
            };
        };
    }
    
    // ==================== Array.prototype.copyWithin Polyfill ====================
    if (!Array.prototype.copyWithin) {
        Array.prototype.copyWithin = function(target, start, end) {
            var O = Object(this);
            var len = O.length >>> 0;
            var to = target >> 0;
            to = to < 0 ? Math.max(len + to, 0) : Math.min(to, len);
            var from = start >> 0;
            from = from < 0 ? Math.max(len + from, 0) : Math.min(from, len);
            var fin = end === undefined ? len : end >> 0;
            fin = fin < 0 ? Math.max(len + fin, 0) : Math.min(fin, len);
            var count = Math.min(fin - from, len - to);
            var direction = 1;
            if (from < to && to < from + count) {
                direction = -1;
                from += count - 1;
                to += count - 1;
            }
            while (count > 0) {
                if (from in O) {
                    O[to] = O[from];
                } else {
                    delete O[to];
                }
                from += direction;
                to += direction;
                count--;
            }
            return O;
        };
    }
    
    // ==================== CustomEvent Polyfill ====================
    if (typeof window.CustomEvent !== 'function') {
        window.CustomEvent = function(event, params) {
            params = params || { bubbles: false, cancelable: false, detail: undefined };
            var evt = document.createEvent('CustomEvent');
            evt.initCustomEvent(event, params.bubbles, params.cancelable, params.detail);
            return evt;
        };
        window.CustomEvent.prototype = window.Event.prototype;
    }
    
    // ==================== TextEncoder/TextDecoder Polyfill ====================
    if (typeof TextEncoder === 'undefined') {
        window.TextEncoder = function() {
            this.encode = function(str) {
                var bytes = [];
                for (var i = 0; i < str.length; i++) {
                    var code = str.charCodeAt(i);
                    if (code < 128) {
                        bytes.push(code);
                    } else if (code < 2048) {
                        bytes.push(192 | (code >> 6), 128 | (code & 63));
                    } else {
                        bytes.push(224 | (code >> 12), 128 | ((code >> 6) & 63), 128 | (code & 63));
                    }
                }
                return new Uint8Array(bytes);
            };
        };
    }
    
    if (typeof TextDecoder === 'undefined') {
        window.TextDecoder = function(encoding) {
            this.decode = function(bytes) {
                var str = '';
                var i = 0;
                while (i < bytes.length) {
                    var byte1 = bytes[i++];
                    if (byte1 < 128) {
                        str += String.fromCharCode(byte1);
                    } else if (byte1 >= 192 && byte1 < 224) {
                        var byte2 = bytes[i++];
                        str += String.fromCharCode(((byte1 & 31) << 6) | (byte2 & 63));
                    } else {
                        var byte2 = bytes[i++];
                        var byte3 = bytes[i++];
                        str += String.fromCharCode(((byte1 & 15) << 12) | ((byte2 & 63) << 6) | (byte3 & 63));
                    }
                }
                return str;
            };
        };
    }
    
    // ==================== AbortController Polyfill ====================
    if (typeof AbortController === 'undefined') {
        window.AbortController = function() {
            this.signal = { aborted: false };
            this.abort = function() {
                this.signal.aborted = true;
            };
        };
    }
    
    // ==================== Object.fromEntries Polyfill ====================
    if (!Object.fromEntries) {
        Object.fromEntries = function(entries) {
            var obj = {};
            for (var i = 0; i < entries.length; i++) {
                var entry = entries[i];
                obj[entry[0]] = entry[1];
            }
            return obj;
        };
    }
    
    // ==================== String.prototype.matchAll Polyfill ====================
    if (!String.prototype.matchAll) {
        String.prototype.matchAll = function(regex) {
            var matches = [];
            var match;
            var flags = regex.flags;
            if (!flags || flags.indexOf('g') === -1) {
                regex = new RegExp(regex.source, flags ? flags + 'g' : 'g');
            }
            while ((match = regex.exec(this)) !== null) {
                matches.push(match);
            }
            return matches;
        };
    }
    
    // ==================== Promise Polyfill ====================
    if (typeof Promise === 'undefined') {
        Promise = function(executor) {
            var self = this;
            self._state = 'pending';
            self._value = undefined;
            self._callbacks = [];
            
            function resolve(value) {
                if (self._state !== 'pending') return;
                self._state = 'fulfilled';
                self._value = value;
                self._callbacks.forEach(function(cb) {
                    setTimeout(function() { cb.onFulfilled(value); }, 0);
                });
            }
            
            function reject(reason) {
                if (self._state !== 'pending') return;
                self._state = 'rejected';
                self._value = reason;
                self._callbacks.forEach(function(cb) {
                    setTimeout(function() { cb.onRejected(reason); }, 0);
                });
            }
            
            try {
                executor(resolve, reject);
            } catch (e) {
                reject(e);
            }
        };
        
        Promise.prototype.then = function(onFulfilled, onRejected) {
            var self = this;
            return new Promise(function(resolve, reject) {
                self._callbacks.push({
                    onFulfilled: function(value) {
                        try {
                            if (typeof onFulfilled === 'function') {
                                resolve(onFulfilled(value));
                            } else {
                                resolve(value);
                            }
                        } catch (e) {
                            reject(e);
                        }
                    },
                    onRejected: function(reason) {
                        try {
                            if (typeof onRejected === 'function') {
                                resolve(onRejected(reason));
                            } else {
                                reject(reason);
                            }
                        } catch (e) {
                            reject(e);
                        }
                    }
                });
            });
        };
        
        Promise.prototype.catch = function(onRejected) {
            return this.then(null, onRejected);
        };
        
        Promise.resolve = function(value) {
            return new Promise(function(resolve) { resolve(value); });
        };
        
        Promise.reject = function(reason) {
            return new Promise(function(_, reject) { reject(reason); });
        };
        
        Promise.all = function(promises) {
            return new Promise(function(resolve, reject) {
                var results = [];
                var count = 0;
                promises.forEach(function(p, i) {
                    Promise.resolve(p).then(function(value) {
                        results[i] = value;
                        count++;
                        if (count === promises.length) resolve(results);
                    }, reject);
                });
            });
        };
        
        Promise.race = function(promises) {
            return new Promise(function(resolve, reject) {
                promises.forEach(function(p) {
                    Promise.resolve(p).then(resolve, reject);
                });
            });
        };
    }
    
    // ==================== Object Polyfills ====================
    if (!Object.entries) {
        Object.entries = function(obj) {
            var ownProps = Object.keys(obj),
                i = ownProps.length,
                resArray = new Array(i);
            while (i--) {
                resArray[i] = [ownProps[i], obj[ownProps[i]]];
            }
            return resArray;
        };
    }
    
    if (!Object.values) {
        Object.values = function(obj) {
            var vals = [];
            for (var key in obj) {
                if (obj.hasOwnProperty(key)) {
                    vals.push(obj[key]);
                }
            }
            return vals;
        };
    }
    
    if (typeof Object.assign !== 'function') {
        Object.assign = function(target) {
            if (target === null || target === undefined) {
                throw new TypeError('Cannot convert undefined or null to object');
            }
            var to = Object(target);
            for (var index = 1; index < arguments.length; index++) {
                var nextSource = arguments[index];
                if (nextSource !== null && nextSource !== undefined) {
                    for (var nextKey in nextSource) {
                        if (Object.prototype.hasOwnProperty.call(nextSource, nextKey)) {
                            to[nextKey] = nextSource[nextKey];
                        }
                    }
                }
            }
            return to;
        };
    }
    
    if (!Object.is) {
        Object.is = function(x, y) {
            if (x === y) {
                return x !== 0 || 1 / x === 1 / y;
            }
            return x !== x && y !== y;
        };
    }
    
    if (!Object.getOwnPropertyDescriptors) {
        Object.getOwnPropertyDescriptors = function(obj) {
            if (obj === null || obj === undefined) {
                throw new TypeError('Cannot convert undefined or null to object');
            }
            var descriptors = {};
            var keys = Object.keys(obj);
            for (var i = 0; i < keys.length; i++) {
                var key = keys[i];
                var descriptor = Object.getOwnPropertyDescriptor(obj, key);
                if (descriptor) {
                    descriptors[key] = descriptor;
                }
            }
            var symbols = Object.getOwnPropertySymbols ? Object.getOwnPropertySymbols(obj) : [];
            for (var j = 0; j < symbols.length; j++) {
                var sym = symbols[j];
                var symDescriptor = Object.getOwnPropertyDescriptor(obj, sym);
                if (symDescriptor) {
                    descriptors[sym] = symDescriptor;
                }
            }
            return descriptors;
        };
    }
    
    if (!Object.getOwnPropertySymbols) {
        Object.getOwnPropertySymbols = function(obj) {
            return [];
        };
    }
    
    if (!Object.getOwnPropertyDescriptor) {
        Object.getOwnPropertyDescriptor = function(obj, prop) {
            if (obj === null || obj === undefined) {
                throw new TypeError('Cannot convert undefined or null to object');
            }
            var descriptor = {
                configurable: true,
                enumerable: true,
                value: obj[prop],
                writable: true
            };
            return descriptor;
        };
    }
    
    // ==================== Array Polyfills ====================
    if (!Array.prototype.includes) {
        Array.prototype.includes = function(searchElement, fromIndex) {
            if (this == null) throw new TypeError('"this" is null or not defined');
            var o = Object(this);
            var len = o.length >>> 0;
            if (len === 0) return false;
            var n = fromIndex | 0;
            var k = Math.max(n >= 0 ? n : len - Math.abs(n), 0);
            while (k < len) {
                if (o[k] === searchElement) return true;
                k++;
            }
            return false;
        };
    }
    
    if (!Array.prototype.find) {
        Array.prototype.find = function(callback) {
            if (this === null) throw new TypeError('Array.prototype.find called on null or undefined');
            if (typeof callback !== 'function') throw new TypeError('callback must be a function');
            var list = Object(this);
            var length = list.length >>> 0;
            var thisArg = arguments[1];
            for (var i = 0; i < length; i++) {
                if (callback.call(thisArg, list[i], i, list)) return list[i];
            }
            return undefined;
        };
    }
    
    if (!Array.prototype.findIndex) {
        Array.prototype.findIndex = function(callback) {
            if (this === null) throw new TypeError('Array.prototype.findIndex called on null or undefined');
            if (typeof callback !== 'function') throw new TypeError('callback must be a function');
            var list = Object(this);
            var length = list.length >>> 0;
            var thisArg = arguments[1];
            for (var i = 0; i < length; i++) {
                if (callback.call(thisArg, list[i], i, list)) return i;
            }
            return -1;
        };
    }
    
    if (!Array.prototype.fill) {
        Array.prototype.fill = function(value, start, end) {
            var O = Object(this);
            var len = O.length >>> 0;
            var k = start === undefined ? 0 : (start < 0 ? Math.max(len + start, 0) : Math.min(start, len));
            var fin = end === undefined ? len : (end < 0 ? Math.max(len + end, 0) : Math.min(end, len));
            while (k < fin) {
                O[k] = value;
                k++;
            }
            return O;
        };
    }
    
    if (!Array.from) {
        Array.from = function(arrayLike, mapFn, thisArg) {
            var items = Object(arrayLike);
            var len = items.length >>> 0;
            var A = typeof this === 'function' ? Object(new this(len)) : new Array(len);
            var k = 0;
            while (k < len) {
                var kValue = items[k];
                A[k] = mapFn ? mapFn.call(thisArg, kValue, k) : kValue;
                k++;
            }
            A.length = len;
            return A;
        };
    }
    
    if (!Array.prototype.flat) {
        Array.prototype.flat = function(depth) {
            depth = depth === undefined ? 1 : depth;
            var result = [];
            (function flatten(arr, d) {
                for (var i = 0; i < arr.length; i++) {
                    if (Array.isArray(arr[i]) && d > 0) {
                        flatten(arr[i], d - 1);
                    } else {
                        result.push(arr[i]);
                    }
                }
            })(this, depth);
            return result;
        };
    }
    
    // ==================== String Polyfills ====================
    if (!String.prototype.includes) {
        String.prototype.includes = function(search, start) {
            if (typeof start !== 'number') start = 0;
            if (start + search.length > this.length) return false;
            return this.indexOf(search, start) !== -1;
        };
    }
    
    if (!String.prototype.startsWith) {
        String.prototype.startsWith = function(searchString, position) {
            position = position || 0;
            return this.substr(position, searchString.length) === searchString;
        };
    }
    
    if (!String.prototype.endsWith) {
        String.prototype.endsWith = function(searchString, position) {
            var subjectString = this.toString();
            if (typeof position !== 'number' || !isFinite(position) || Math.floor(position) !== position || position > subjectString.length) {
                position = subjectString.length;
            }
            position -= searchString.length;
            var lastIndex = subjectString.lastIndexOf(searchString, position);
            return lastIndex !== -1 && lastIndex === position;
        };
    }
    
    if (!String.prototype.repeat) {
        String.prototype.repeat = function(count) {
            if (this == null) throw new TypeError('can\'t convert ' + this + ' to object');
            var str = '' + this;
            count = +count;
            if (count != count) count = 0;
            if (count < 0) throw new RangeError('repeat count must be non-negative');
            if (count == Infinity) throw new RangeError('repeat count must be less than infinity');
            count = Math.floor(count);
            if (str.length == 0 || count == 0) return '';
            if (str.length * count >= 1 << 28) throw new RangeError('repeat count must not overflow maximum string size');
            var rpt = '';
            for (;;) {
                if ((count & 1) == 1) rpt += str;
                count >>>= 1;
                if (count == 0) break;
                str += str;
            }
            return rpt;
        };
    }
    
    if (!String.prototype.padStart) {
        String.prototype.padStart = function(maxLength, fillString) {
            var str = String(this);
            if (str.length >= maxLength) return str;
            fillString = fillString || ' ';
            var fillLen = maxLength - str.length;
            var fill = '';
            while (fill.length < fillLen) {
                fill += fillString;
            }
            return fill.slice(0, fillLen) + str;
        };
    }
    
    if (!String.prototype.padEnd) {
        String.prototype.padEnd = function(maxLength, fillString) {
            var str = String(this);
            if (str.length >= maxLength) return str;
            fillString = fillString || ' ';
            var fillLen = maxLength - str.length;
            var fill = '';
            while (fill.length < fillLen) {
                fill += fillString;
            }
            return str + fill.slice(0, fillLen);
        };
    }
    
    if (!String.prototype.trim) {
        String.prototype.trim = function() {
            return this.replace(/^[\s\uFEFF\xA0]+|[\s\uFEFF\xA0]+$/g, '');
        };
    }
    
    if (!String.prototype.trimStart) {
        String.prototype.trimStart = function() {
            return this.replace(/^[\s\uFEFF\xA0]+/, '');
        };
    }
    
    if (!String.prototype.trimEnd) {
        String.prototype.trimEnd = function() {
            return this.replace(/[\s\uFEFF\xA0]+$/, '');
        };
    }
    
    // ==================== Number Polyfills ====================
    if (!Number.isNaN) {
        Number.isNaN = function(value) {
            return typeof value === 'number' && isNaN(value);
        };
    }
    
    if (!Number.isFinite) {
        Number.isFinite = function(value) {
            return typeof value === 'number' && isFinite(value);
        };
    }
    
    if (!Number.isInteger) {
        Number.isInteger = function(value) {
            return typeof value === 'number' && isFinite(value) && Math.floor(value) === value;
        };
    }
    
    if (!Number.isSafeInteger) {
        Number.isSafeInteger = function(value) {
            return Number.isInteger(value) && Math.abs(value) <= Number.MAX_SAFE_INTEGER;
        };
    }
    
    if (!Number.MAX_SAFE_INTEGER) {
        Number.MAX_SAFE_INTEGER = 9007199254740991;
    }
    
    if (!Number.MIN_SAFE_INTEGER) {
        Number.MIN_SAFE_INTEGER = -9007199254740991;
    }
    
    // ==================== Date Polyfills ====================
    if (!Date.now) {
        Date.now = function() {
            return new Date().getTime();
        };
    }
    
    if (!Date.prototype.toISOString) {
        Date.prototype.toISOString = function() {
            function pad(n) { return n < 10 ? '0' + n : n; }
            return this.getUTCFullYear() + '-' +
                pad(this.getUTCMonth() + 1) + '-' +
                pad(this.getUTCDate()) + 'T' +
                pad(this.getUTCHours()) + ':' +
                pad(this.getUTCMinutes()) + ':' +
                pad(this.getUTCSeconds()) + '.' +
                (this.getUTCMilliseconds() / 1000).toFixed(3).slice(2, 5) + 'Z';
        };
    }
    
    // ==================== requestAnimationFrame Polyfill ====================
    if (!window.requestAnimationFrame) {
        var lastTime = 0;
        window.requestAnimationFrame = function(callback) {
            var currTime = new Date().getTime();
            var timeToCall = Math.max(0, 16 - (currTime - lastTime));
            var id = window.setTimeout(function() {
                callback(currTime + timeToCall);
            }, timeToCall);
            lastTime = currTime + timeToCall;
            return id;
        };
    }
    
    if (!window.cancelAnimationFrame) {
        window.cancelAnimationFrame = function(id) {
            clearTimeout(id);
        };
    }
    
    // ==================== performance.now Polyfill ====================
    if (!window.performance) {
        window.performance = {};
    }
    
    if (!window.performance.now) {
        var startTime = Date.now();
        window.performance.now = function() {
            return Date.now() - startTime;
        };
    }
    
    // ==================== console Polyfill ====================
    if (typeof console === 'undefined') {
        window.console = {
            log: function() {},
            warn: function() {},
            error: function() {},
            info: function() {},
            debug: function() {},
            trace: function() {},
            dir: function() {},
            dirxml: function() {},
            group: function() {},
            groupEnd: function() {},
            time: function() {},
            timeEnd: function() {}
        };
    }
    
    // ==================== Function.prototype.bind Polyfill ====================
    if (!Function.prototype.bind) {
        Function.prototype.bind = function(oThis) {
            if (typeof this !== 'function') {
                throw new TypeError('Function.prototype.bind - what is trying to be bound is not callable');
            }
            var aArgs = Array.prototype.slice.call(arguments, 1);
            var fToBind = this;
            var fNOP = function() {};
            var fBound = function() {
                return fToBind.apply(this instanceof fNOP ? this : oThis, aArgs.concat(Array.prototype.slice.call(arguments)));
            };
            if (this.prototype) {
                fNOP.prototype = this.prototype;
            }
            fBound.prototype = new fNOP();
            return fBound;
        };
    }
    
    // ==================== Array.isArray Polyfill ====================
    if (!Array.isArray) {
        Array.isArray = function(arg) {
            return Object.prototype.toString.call(arg) === '[object Array]';
        };
    }
    
    // ==================== JSON Polyfill ====================
    if (typeof JSON === 'undefined') {
        JSON = {
            parse: function(str) {
                return eval('(' + str + ')');
            },
            stringify: function(obj) {
                var t = typeof obj;
                if (t !== 'object' || obj === null) {
                    if (t === 'string') return '"' + obj.replace(/"/g, '\\"') + '"';
                    return String(obj);
                }
                var n, v, json = [], arr = Array.isArray(obj);
                for (n in obj) {
                    v = obj[n];
                    t = typeof v;
                    if (t === 'string') v = '"' + v.replace(/"/g, '\\"') + '"';
                    else if (t === 'object' && v !== null) v = JSON.stringify(v);
                    json.push((arr ? '' : '"' + n + '":') + String(v));
                }
                return (arr ? '[' : '{') + String(json) + (arr ? ']' : '}');
            }
        };
    }
    
    // ==================== CSS Flexbox Fallback ====================
    function fixFlexbox() {
        var elements = document.querySelectorAll('*');
        for (var i = 0; i < elements.length; i++) {
            var el = elements[i];
            var style = window.getComputedStyle(el);
            
            if (style.display === 'flex') {
                el.style.display = '-webkit-box';
                el.style.display = '-webkit-flex';
            }
            
            if (style.display === 'inline-flex') {
                el.style.display = '-webkit-inline-box';
                el.style.display = '-webkit-inline-flex';
            }
        }
    }
    
    // ==================== CSS Grid Fallback ====================
    function fixGrid() {
        var elements = document.querySelectorAll('*');
        for (var i = 0; i < elements.length; i++) {
            var el = elements[i];
            var style = window.getComputedStyle(el);
            
            if (style.display === 'grid') {
                el.style.display = '-webkit-box';
                el.style.display = 'block';
            }
        }
    }
    
    // ==================== Remove Theme Color ====================
    function removeThemeColor() {
        var metaTags = document.querySelectorAll('meta[name="theme-color"], meta[name="msapplication-navbutton-color"], meta[name="apple-mobile-web-app-status-bar-style"]');
        for (var i = 0; i < metaTags.length; i++) {
            metaTags[i].parentNode.removeChild(metaTags[i]);
        }
    }
    
    // ==================== Fix Common CSS Issues ====================
    function injectCommonCssFixes() {
        var style = document.createElement('style');
        style.textContent = '\
            * { -webkit-box-sizing: border-box; box-sizing: border-box; }\
            img, video, iframe { max-width: 100%; height: auto; }\
            body { -webkit-text-size-adjust: 100%; word-wrap: break-word; }\
            [style*="flex"] { display: -webkit-box; display: -webkit-flex; }\
            [style*="flex-direction: column"] { -webkit-box-orient: vertical; -webkit-flex-direction: column; }\
            [style*="flex-direction: row"] { -webkit-box-orient: horizontal; -webkit-flex-direction: row; }\
            [style*="justify-content: center"] { -webkit-box-pack: center; -webkit-justify-content: center; }\
            [style*="justify-content: space-between"] { -webkit-box-pack: justify; -webkit-justify-content: space-between; }\
            [style*="align-items: center"] { -webkit-box-align: center; -webkit-align-items: center; }\
            [style*="flex-wrap: wrap"] { -webkit-flex-wrap: wrap; }\
            input, textarea, select { -webkit-appearance: none; }\
        ';
        if (document.head) {
            document.head.appendChild(style);
        }
    }
    
    // ==================== Initialize ====================
    function init() {
        removeThemeColor();
        injectCommonCssFixes();
        fixFlexbox();
        fixGrid();
    }
    
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
    
    // ==================== Observe Dynamic Changes ====================
    if (typeof MutationObserver !== 'undefined') {
        var observer = new MutationObserver(function(mutations) {
            for (var i = 0; i < mutations.length; i++) {
                var addedNodes = mutations[i].addedNodes;
                for (var j = 0; j < addedNodes.length; j++) {
                    var node = addedNodes[j];
                    if (node.nodeType === 1) {
                        if (node.tagName === 'META' && (node.getAttribute('name') === 'theme-color' || node.getAttribute('name') === 'msapplication-navbutton-color')) {
                            node.parentNode.removeChild(node);
                        }
                    }
                }
            }
        });
        
        if (document.head) {
            observer.observe(document.head, { childList: true, subtree: true });
        } else {
            document.addEventListener('DOMContentLoaded', function() {
                if (document.head) {
                    observer.observe(document.head, { childList: true, subtree: true });
                }
            });
        }
    }
    
    // ==================== DOM Polyfills ====================
    if (!Element.prototype.append) {
        Element.prototype.append = function() {
            for (var i = 0; i < arguments.length; i++) {
                var arg = arguments[i];
                if (typeof arg === 'string') {
                    this.appendChild(document.createTextNode(arg));
                } else if (arg && arg.nodeType) {
                    this.appendChild(arg);
                }
            }
        };
    }
    
    if (!Element.prototype.prepend) {
        Element.prototype.prepend = function() {
            var firstChild = this.firstChild;
            for (var i = 0; i < arguments.length; i++) {
                var arg = arguments[i];
                var node;
                if (typeof arg === 'string') {
                    node = document.createTextNode(arg);
                } else if (arg && arg.nodeType) {
                    node = arg;
                }
                if (node) {
                    if (firstChild) {
                        this.insertBefore(node, firstChild);
                    } else {
                        this.appendChild(node);
                    }
                }
            }
        };
    }
    
    if (!Element.prototype.remove) {
        Element.prototype.remove = function() {
            if (this.parentNode) {
                this.parentNode.removeChild(this);
            }
        };
    }
    
    if (!Element.prototype.before) {
        Element.prototype.before = function() {
            var parent = this.parentNode;
            if (!parent) return;
            for (var i = 0; i < arguments.length; i++) {
                var arg = arguments[i];
                var node;
                if (typeof arg === 'string') {
                    node = document.createTextNode(arg);
                } else if (arg && arg.nodeType) {
                    node = arg;
                }
                if (node) {
                    parent.insertBefore(node, this);
                }
            }
        };
    }
    
    if (!Element.prototype.after) {
        Element.prototype.after = function() {
            var parent = this.parentNode;
            if (!parent) return;
            var nextSibling = this.nextSibling;
            for (var i = 0; i < arguments.length; i++) {
                var arg = arguments[i];
                var node;
                if (typeof arg === 'string') {
                    node = document.createTextNode(arg);
                } else if (arg && arg.nodeType) {
                    node = arg;
                }
                if (node) {
                    if (nextSibling) {
                        parent.insertBefore(node, nextSibling);
                    } else {
                        parent.appendChild(node);
                    }
                }
            }
        };
    }
    
    if (!Element.prototype.replaceWith) {
        Element.prototype.replaceWith = function() {
            var parent = this.parentNode;
            if (!parent) return;
            for (var i = 0; i < arguments.length; i++) {
                var arg = arguments[i];
                var node;
                if (typeof arg === 'string') {
                    node = document.createTextNode(arg);
                } else if (arg && arg.nodeType) {
                    node = arg;
                }
                if (node) {
                    parent.insertBefore(node, this);
                }
            }
            parent.removeChild(this);
        };
    }
    
    if (!Element.prototype.cloneNode) {
        Element.prototype.cloneNode = function(deep) {
            return this.cloneNode(deep);
        };
    }
    
    try {
        if (!document.head) {
            Object.defineProperty(document, 'head', {
                get: function() {
                    return document.getElementsByTagName('head')[0] || null;
                },
                configurable: true
            });
        }
    } catch (e) {
        // document.head is read-only in some browsers, ignore
    }
    
    try {
        if (!document.body) {
            Object.defineProperty(document, 'body', {
                get: function() {
                    return document.getElementsByTagName('body')[0] || null;
                },
                configurable: true
            });
        }
    } catch (e) {
        // document.body is read-only in some browsers, ignore
    }
    
    // ==================== Global Error Handler ====================
    window.addEventListener('error', function(e) {
        if (e.message && (
            e.message.indexOf('Unexpected token') !== -1 ||
            e.message.indexOf('SyntaxError') !== -1 ||
            e.message.indexOf('Unexpected identifier') !== -1 ||
            e.message.indexOf('Unexpected number') !== -1 ||
            e.message.indexOf('Unexpected string') !== -1 ||
            e.message.indexOf('bugsnag') !== -1
        )) {
            console.warn('OldNetPlay: Syntax error suppressed:', e.message);
            e.preventDefault();
            e.stopPropagation();
            e.stopImmediatePropagation();
            return false;
        }
        console.warn('OldNetPlay: Script error caught:', e.message);
        return true;
    }, true);
    
    window.addEventListener('unhandledrejection', function(e) {
        console.warn('OldNetPlay: Unhandled promise rejection:', e.reason);
        e.preventDefault();
    });
    
    // Block bugsnag and similar error reporting
    window.addEventListener('beforeunload', function(e) {
        if (window.location.href.indexOf('bugsnag') !== -1 || 
            window.location.href.indexOf('sentry') !== -1) {
            e.preventDefault();
            e.stopPropagation();
            return false;
        }
    }, true);
    
    // ==================== JavaScript Syntax Downgrader ====================
    window.OldNetPlayDowngrader = {
        downgradeJS: function(code) {
            if (!code || typeof code !== 'string') return code;
            
            try {
                var result = code;
                
                result = this.removeComments(result);
                result = this.convertConstLetToVar(result);
                result = this.convertArrowFunctions(result);
                result = this.convertTemplateStrings(result);
                result = this.convertDefaultParams(result);
                result = this.convertSpreadOperator(result);
                
                return result;
            } catch (e) {
                console.warn('OldNetPlay: JS downgrade failed:', e.message);
                return code;
            }
        },
        
        removeComments: function(code) {
            code = code.replace(/\/\*[\s\S]*?\*\//g, '');
            code = code.replace(/\/\/.*?(\n|$)/g, '$1');
            return code;
        },
        
        convertConstLetToVar: function(code) {
            code = code.replace(/\bconst\s+/g, 'var ');
            code = code.replace(/\blet\s+/g, 'var ');
            return code;
        },
        
        convertArrowFunctions: function(code) {
            var arrowRegex = /(\([^)]*\)|[a-zA-Z_$][a-zA-Z0-9_$]*)\s*=>\s*(\{[^}]*\}|[^;,\n}]+)/g;
            code = code.replace(arrowRegex, function(match, params, body) {
                if (body.trim().startsWith('{')) {
                    return 'function' + params + ' ' + body;
                } else {
                    return 'function' + params + ' { return ' + body + '; }';
                }
            });
            return code;
        },
        
        convertTemplateStrings: function(code) {
            var templateRegex = /`([^`]*(?:\$\{[^}]*\}[^`]*)*)`/g;
            
            function convertTemplate(template) {
                var result = [];
                var lastIndex = 0;
                var exprRegex = /\$\{([^}]*)\}/g;
                var match;
                
                while ((match = exprRegex.exec(template)) !== null) {
                    if (match.index > lastIndex) {
                        result.push('"' + template.substring(lastIndex, match.index).replace(/"/g, '\\"').replace(/\n/g, '\\n') + '"');
                    }
                    result.push('String(' + match[1] + ')');
                    lastIndex = match.index + match[0].length;
                }
                
                if (lastIndex < template.length) {
                    result.push('"' + template.substring(lastIndex).replace(/"/g, '\\"').replace(/\n/g, '\\n') + '"');
                }
                
                return result.length > 0 ? result.join(' + ') : '""';
            }
            
            code = code.replace(templateRegex, function(match, content) {
                return convertTemplate(content);
            });
            
            return code;
        },
        
        convertDefaultParams: function(code) {
            var defaultParamRegex = /function\s*\(([^)]*)\)/g;
            
            code = code.replace(defaultParamRegex, function(match, params) {
                var paramList = params.split(',');
                var hasDefault = false;
                var newParams = [];
                var checks = [];
                
                for (var i = 0; i < paramList.length; i++) {
                    var param = paramList[i].trim();
                    if (param.indexOf('=') !== -1) {
                        hasDefault = true;
                        var parts = param.split('=');
                        var name = parts[0].trim();
                        var value = parts.slice(1).join('=').trim();
                        newParams.push(name);
                        checks.push('if (' + name + ' === undefined) ' + name + ' = ' + value + ';');
                    } else {
                        newParams.push(param);
                    }
                }
                
                if (hasDefault) {
                    return 'function(' + newParams.join(', ') + ') { ' + checks.join(' ') + ' ';
                }
                return match;
            });
            
            return code;
        },
        
        convertSpreadOperator: function(code) {
            code = code.replace(/\.\.\.([a-zA-Z_$][a-zA-Z0-9_$]*)/g, '$1.slice()');
            return code;
        },
        
        wrapScript: function(code, url) {
            try {
                var downgraded = this.downgradeJS(code);
                return '(function() { try { ' + downgraded + ' } catch(e) { console.warn("OldNetPlay: Script error in ' + url + ':", e.message); } })();';
            } catch (e) {
                return code;
            }
        }
    };
    
    // ==================== Console Enhancement ====================
    if (!console.table) {
        console.table = function(data) {
            console.log(JSON.stringify(data, null, 2));
        };
    }
    
    if (!console.groupCollapsed) {
        console.groupCollapsed = console.group || function() {};
    }
    
    if (!console.timeStamp) {
        console.timeStamp = function() {};
    }
    
    if (!console.profile) {
        console.profile = function() {};
    }
    
    if (!console.profileEnd) {
        console.profileEnd = function() {};
    }

})();
