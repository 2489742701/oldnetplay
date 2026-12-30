(function() {
    'use strict';

    if (window.__polyfillInjected) return;
    window.__polyfillInjected = true;

    // ==================== core-js: Object.assign ====================
    if (typeof Object.assign !== 'function') {
        Object.assign = function(target, varArgs) {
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

    // ==================== core-js: Object.values ====================
    if (!Object.values) {
        Object.values = function(obj) {
            var vals = [];
            for (var key in obj) {
                if (Object.prototype.hasOwnProperty.call(obj, key)) {
                    vals.push(obj[key]);
                }
            }
            return vals;
        };
    }

    // ==================== core-js: Object.entries ====================
    if (!Object.entries) {
        Object.entries = function(obj) {
            var entries = [];
            for (var key in obj) {
                if (Object.prototype.hasOwnProperty.call(obj, key)) {
                    entries.push([key, obj[key]]);
                }
            }
            return entries;
        };
    }

    // ==================== core-js: Object.getOwnPropertyDescriptors ====================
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
            return descriptors;
        };
    }

    // ==================== core-js: Object.is ====================
    if (!Object.is) {
        Object.is = function(x, y) {
            if (x === y) {
                return x !== 0 || 1 / x === 1 / y;
            }
            return x !== x && y !== y;
        };
    }

    // ==================== core-js: Array.from ====================
    if (!Array.from) {
        Array.from = function(items, mapFn, thisArg) {
            var A = [];
            if (items && typeof items[Symbol.iterator] === 'function') {
                var iter = items[Symbol.iterator]();
                var result;
                while (!(result = iter.next()).done) {
                    A.push(mapFn ? mapFn.call(thisArg, result.value) : result.value);
                }
            } else if (items && typeof items.length === 'number') {
                for (var k = 0; k < items.length; k++) {
                    A.push(mapFn ? mapFn.call(thisArg, items[k]) : items[k]);
                }
            }
            return A;
        };
    }

    // ==================== core-js: Array.of ====================
    if (!Array.of) {
        Array.of = function() {
            return Array.prototype.slice.call(arguments);
        };
    }

    // ==================== core-js: Array.prototype.includes ====================
    if (!Array.prototype.includes) {
        Array.prototype.includes = function(searchElement, fromIndex) {
            if (this === null || this === undefined) {
                throw new TypeError('Array.prototype.includes called on null or undefined');
            }
            var O = Object(this);
            var len = O.length >>> 0;
            if (len === 0) return false;
            var n = fromIndex | 0;
            var k = n >= 0 ? n : Math.max(len + n, 0);
            while (k < len) {
                var currentElement = O[k];
                if (searchElement === currentElement ||
                    (searchElement !== searchElement && currentElement !== currentElement)) {
                    return true;
                }
                k++;
            }
            return false;
        };
    }

    // ==================== core-js: Array.prototype.find ====================
    if (!Array.prototype.find) {
        Array.prototype.find = function(predicate, thisArg) {
            if (this === null || this === undefined) {
                throw new TypeError('Array.prototype.find called on null or undefined');
            }
            if (typeof predicate !== 'function') {
                throw new TypeError('predicate must be a function');
            }
            var list = Object(this);
            var length = list.length >>> 0;
            for (var i = 0; i < length; i++) {
                if (predicate.call(thisArg, list[i], i, list)) {
                    return list[i];
                }
            }
            return undefined;
        };
    }

    // ==================== core-js: Array.prototype.findIndex ====================
    if (!Array.prototype.findIndex) {
        Array.prototype.findIndex = function(predicate, thisArg) {
            if (this === null || this === undefined) {
                throw new TypeError('Array.prototype.findIndex called on null or undefined');
            }
            if (typeof predicate !== 'function') {
                throw new TypeError('predicate must be a function');
            }
            var list = Object(this);
            var length = list.length >>> 0;
            for (var i = 0; i < length; i++) {
                if (predicate.call(thisArg, list[i], i, list)) {
                    return i;
                }
            }
            return -1;
        };
    }

    // ==================== core-js: Array.prototype.flat ====================
    if (!Array.prototype.flat) {
        Array.prototype.flat = function(depth) {
            depth = depth === undefined ? 1 : Math.floor(depth);
            if (depth < 0) depth = 0;
            var flattened = [];
            var flatten = function(arr, d) {
                for (var i = 0; i < arr.length; i++) {
                    if (Array.isArray(arr[i]) && d > 0) {
                        flatten(arr[i], d - 1);
                    } else {
                        flattened.push(arr[i]);
                    }
                }
            };
            flatten(this, depth);
            return flattened;
        };
    }

    // ==================== core-js: Array.prototype.flatMap ====================
    if (!Array.prototype.flatMap) {
        Array.prototype.flatMap = function(callback, thisArg) {
            return this.map(callback, thisArg).flat(1);
        };
    }

    // ==================== core-js: String.prototype.includes ====================
    if (!String.prototype.includes) {
        String.prototype.includes = function(search, start) {
            if (typeof start === 'number') {
                if (start + search.length > this.length) return false;
            } else {
                start = 0;
            }
            return this.indexOf(search, start) !== -1;
        };
    }

    // ==================== core-js: String.prototype.startsWith ====================
    if (!String.prototype.startsWith) {
        String.prototype.startsWith = function(searchString, position) {
            position = position || 0;
            return this.substr(position, searchString.length) === searchString;
        };
    }

    // ==================== core-js: String.prototype.endsWith ====================
    if (!String.prototype.endsWith) {
        String.prototype.endsWith = function(searchString, endPosition) {
            endPosition = endPosition === undefined ? this.length : endPosition;
            var subjectString = this.substring(0, endPosition);
            return subjectString.substr(subjectString.length - searchString.length) === searchString;
        };
    }

    // ==================== core-js: String.prototype.repeat ====================
    // 优化说明：修复严格模式下"Invalid left-hand side in assignment"错误
    // 原代码 this += this 在严格模式下非法，因为函数内this是只读的
    // 改用局部变量str累积结果，避免对this赋值
    if (!String.prototype.repeat) {
        String.prototype.repeat = function(count) {
            if (count < 0 || count === Infinity) {
                throw new RangeError('Invalid count value');
            }
            count = Math.floor(count);
            if (count === 0) return '';
            var str = '';
            var base = String(this);
            while (count > 0) {
                if (count & 1) str += base;
                count >>= 1;
                if (count > 0) base += base;
            }
            return str;
        };
    }

    // ==================== core-js: String.prototype.padStart ====================
    if (!String.prototype.padStart) {
        String.prototype.padStart = function padStart(targetLength, padString) {
            targetLength = targetLength >> 0;
            padString = String(padString || ' ');
            if (this.length > targetLength) return String(this);
            targetLength = targetLength - this.length;
            if (targetLength > padString.length) {
                padString += padString.repeat(targetLength / padString.length);
            }
            return padString.slice(0, targetLength) + String(this);
        };
    }

    // ==================== core-js: String.prototype.padEnd ====================
    if (!String.prototype.padEnd) {
        String.prototype.padEnd = function padEnd(targetLength, padString) {
            targetLength = targetLength >> 0;
            padString = String(padString || ' ');
            if (this.length > targetLength) return String(this);
            targetLength = targetLength - this.length;
            if (targetLength > padString.length) {
                padString += padString.repeat(targetLength / padString.length);
            }
            return String(this) + padString.slice(0, targetLength);
        };
    }

    // ==================== core-js: String.prototype.trimStart/trimEnd ====================
    if (!String.prototype.trimStart) {
        String.prototype.trimStart = String.prototype.trimLeft || function() {
            return this.replace(/^\s+/, '');
        };
    }
    if (!String.prototype.trimEnd) {
        String.prototype.trimEnd = String.prototype.trimRight || function() {
            return this.replace(/\s+$/, '');
        };
    }

    // ==================== core-js: Number.isFinite ====================
    if (!Number.isFinite) {
        Number.isFinite = function(value) {
            return typeof value === 'number' && isFinite(value);
        };
    }

    // ==================== core-js: Number.isNaN ====================
    if (!Number.isNaN) {
        Number.isNaN = function(value) {
            return typeof value === 'number' && value !== value;
        };
    }

    // ==================== core-js: Number.isInteger ====================
    if (!Number.isInteger) {
        Number.isInteger = function(value) {
            return typeof value === 'number' && isFinite(value) && Math.floor(value) === value;
        };
    }

    // ==================== core-js: Number.isSafeInteger ====================
    if (!Number.isSafeInteger) {
        Number.isSafeInteger = function(value) {
            return Number.isInteger(value) && Math.abs(value) <= Number.MAX_SAFE_INTEGER;
        };
    }

    // ==================== core-js: Math.trunc ====================
    if (!Math.trunc) {
        Math.trunc = function(v) {
            v = +v;
            if (!isFinite(v)) return v;
            return (v - v % 1) || (v < 0 ? -0 : v === 0 ? 0 : 0);
        };
    }

    // ==================== core-js: Math.sign ====================
    if (!Math.sign) {
        Math.sign = function(x) {
            x = +x;
            if (x === 0 || isNaN(x)) return x;
            return x > 0 ? 1 : -1;
        };
    }

    // ==================== core-js: Math.cbrt ====================
    if (!Math.cbrt) {
        Math.cbrt = function(x) {
            return Math.sign(x) * Math.pow(Math.abs(x), 1 / 3);
        };
    }

    // ==================== core-js: Symbol (if missing) ====================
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

    // ==================== regenerator-runtime minimal ====================
    if (typeof regeneratorRuntime === 'undefined') {
        try {
            (function(global) {
                var runtime = {};
                var GenStateSuspendedStart = "suspendedStart";
                var GenStateSuspendedYield = "suspendedYield";
                var GenStateExecuting = "executing";
                var GenStateCompleted = "completed";

                function wrap(innerFn, outerFn, self, tryLocsList) {
                    var generator = Object.create(GenPrototype);
                    generator._invoke = makeInvokeMethod(innerFn, self, tryLocsList || []);
                    return generator;
                }

                function makeInvokeMethod(innerFn, self, tryLocsList) {
                    var state = GenStateSuspendedStart;
                    return function invoke(method, arg) {
                        if (state === GenStateExecuting) {
                            throw new Error("Generator is already running");
                        }
                        if (state === GenStateCompleted) {
                            if (method === "throw") throw arg;
                            return { value: undefined, done: true };
                        }
                        while (true) {
                            var delegate = null;
                            try {
                                var result = innerFn.call(self, method, arg);
                            } catch (e) {
                                state = GenStateCompleted;
                                if (method === "throw") throw e;
                                return { value: e, done: true };
                            }
                            if (result && typeof result === 'object') {
                                if (result.type === "normal") {
                                    state = result.done ? GenStateCompleted : GenStateSuspendedYield;
                                    return { value: result.value, done: result.done || false };
                                } else if (result.type === "throw") {
                                    state = GenStateCompleted;
                                    throw result.value;
                                } else if (result.type === "return") {
                                    state = GenStateCompleted;
                                    return { value: result.value, done: true };
                                }
                            }
                            if (method === "next") {
                                if (state === GenStateSuspendedStart) state = GenStateExecuting;
                            } else if (method === "throw") {
                                state = GenStateCompleted;
                                throw arg;
                            } else if (method === "return") {
                                state = GenStateCompleted;
                                return { value: arg, done: true };
                            }
                        }
                    };
                }

                var GenPrototype = {};
                if (typeof Symbol !== 'undefined' && Symbol.iterator) {
                    GenPrototype[Symbol.iterator] = function() { return this; };
                }
                GenPrototype.next = function(arg) { return this._invoke("next", arg); };
                GenPrototype.throw = function(arg) { return this._invoke("throw", arg); };
                GenPrototype.return = function(arg) { return this._invoke("return", arg); };

                runtime.wrap = wrap;
                runtime.isGeneratorFunction = function(genFun) {
                    return typeof genFun === 'function' && genFun.constructor && genFun.constructor.name === 'GeneratorFunction';
                };
                runtime.mark = function(genFun) {
                    genFun.prototype = Object.create(GenPrototype);
                    genFun.prototype.constructor = genFun;
                    if (typeof Symbol !== 'undefined' && Symbol.toStringTag) {
                        Object.defineProperty(genFun.prototype, Symbol.toStringTag, { value: 'Generator' });
                    }
                    return genFun;
                };
                runtime.awrap = function(arg) { return { __await: arg }; };

                function AsyncGenerator(genFun) {
                    this._gen = genFun;
                }
                AsyncGenerator.prototype.next = function(arg) { return this._gen.next(arg); };
                AsyncGenerator.prototype.throw = function(arg) { return this._gen.throw(arg); };
                AsyncGenerator.prototype.return = function(arg) { return this._gen.return(arg); };
                if (typeof Symbol !== 'undefined' && Symbol.asyncIterator) {
                    AsyncGenerator.prototype[Symbol.asyncIterator] = function() { return this; };
                }

                runtime.async = function(innerFn, outerFn, self, tryLocsList) {
                    var iter = new AsyncGenerator(wrap(innerFn, outerFn, self, tryLocsList || []));
                    return runtime.isGeneratorFunction(outerFn) ? iter : iter.next();
                };

                global.regeneratorRuntime = runtime;
            })(window);
        } catch (e) {}
    }

    // ==================== URLSearchParams Polyfill ====================
    if (typeof URLSearchParams === 'undefined') {
        (function(global) {
            var DECODE = function(str) {
                return decodeURIComponent(str.replace(/\+/g, ' '));
            };
            var ENCODE = function(str) {
                return encodeURIComponent(str).replace(/%20/, '+');
            };
            global.URLSearchParams = function(init) {
                this._pairs = [];
                if (typeof init === 'string') {
                    init = init.replace(/^\?/, '');
                    if (init) {
                        var pairs = init.split('&');
                        for (var i = 0; i < pairs.length; i++) {
                            var pair = pairs[i];
                            var idx = pair.indexOf('=');
                            if (idx === -1) {
                                this._pairs.push([DECODE(pair), '']);
                            } else {
                                this._pairs.push([DECODE(pair.slice(0, idx)), DECODE(pair.slice(idx + 1))]);
                            }
                        }
                    }
                } else if (init && typeof init.forEach === 'function') {
                    init.forEach(function(value, key) {
                        this._pairs.push([key, value]);
                    }.bind(this));
                }
            };
            var USP = URLSearchParams.prototype;
            USP.append = function(name, value) {
                this._pairs.push([name, value]);
            };
            USP.delete = function(name) {
                this._pairs = this._pairs.filter(function(pair) { return pair[0] !== name; });
            };
            USP.get = function(name) {
                for (var i = 0; i < this._pairs.length; i++) {
                    if (this._pairs[i][0] === name) return this._pairs[i][1];
                }
                return null;
            };
            USP.getAll = function(name) {
                var result = [];
                for (var i = 0; i < this._pairs.length; i++) {
                    if (this._pairs[i][0] === name) result.push(this._pairs[i][1]);
                }
                return result;
            };
            USP.has = function(name) {
                for (var i = 0; i < this._pairs.length; i++) {
                    if (this._pairs[i][0] === name) return true;
                }
                return false;
            };
            USP.set = function(name, value) {
                var found = false;
                this._pairs = this._pairs.filter(function(pair) {
                    if (pair[0] === name) {
                        if (!found) {
                            pair[1] = value;
                            found = true;
                            return true;
                        }
                        return false;
                    }
                    return true;
                });
                if (!found) this._pairs.push([name, value]);
            };
            USP.sort = function() {
                this._pairs.sort(function(a, b) { return a[0] > b[0] ? 1 : -1; });
            };
            USP.forEach = function(callback, thisArg) {
                for (var i = 0; i < this._pairs.length; i++) {
                    callback.call(thisArg, this._pairs[i][1], this._pairs[i][0], this);
                }
            };
            USP.toString = function() {
                return this._pairs.map(function(pair) {
                    return ENCODE(pair[0]) + '=' + ENCODE(pair[1]);
                }).join('&');
            };
            USP.entries = function() {
                var pairs = this._pairs.slice();
                var index = 0;
                return {
                    next: function() {
                        if (index < pairs.length) {
                            return { value: pairs[index++], done: false };
                        }
                        return { value: undefined, done: true };
                    }
                };
            };
            USP.keys = function() {
                var pairs = this._pairs.slice();
                var index = 0;
                return {
                    next: function() {
                        if (index < pairs.length) return { value: pairs[index++][0], done: false };
                        return { value: undefined, done: true };
                    }
                };
            };
            USP.values = function() {
                var pairs = this._pairs.slice();
                var index = 0;
                return {
                    next: function() {
                        if (index < pairs.length) return { value: pairs[index++][1], done: false };
                        return { value: undefined, done: true };
                    }
                };
            };
            if (typeof Symbol !== 'undefined' && Symbol.toStringTag) {
                Object.defineProperty(URLSearchParams.prototype, Symbol.toStringTag, { value: 'URLSearchParams' });
            }
        })(window);
    }

    // ==================== URL Polyfill ====================
    if (typeof URL === 'undefined') {
        (function(global) {
            global.URL = function(url, base) {
                var parser = document.createElement('a');
                if (base) {
                    parser.href = base;
                    if (url.charAt(0) === '/') {
                        parser.href = parser.origin + url;
                    } else {
                        parser.href = base.substring(0, base.lastIndexOf('/') + 1) + url;
                    }
                } else {
                    parser.href = url;
                }
                this.href = parser.href;
                this.protocol = parser.protocol;
                this.host = parser.host;
                this.hostname = parser.hostname;
                this.port = parser.port;
                this.pathname = parser.pathname;
                this.search = parser.search;
                this.hash = parser.hash;
                this.origin = parser.protocol + '//' + parser.host;
                Object.defineProperty(this, 'searchParams', {
                    get: function() {
                        return new URLSearchParams(this.search);
                    }
                });
            };
        })(window);
    }

    // ==================== Element.prototype.append/prepend/remove ====================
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
            if (this.parentNode) this.parentNode.removeChild(this);
        };
    }
    if (!Element.prototype.closest) {
        Element.prototype.closest = function(selector) {
            var el = this;
            while (el) {
                if (el.matches && el.matches(selector)) return el;
                el = el.parentElement;
            }
            return null;
        };
    }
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

    // ==================== NodeList.prototype.forEach ====================
    if (window.NodeList && !NodeList.prototype.forEach) {
        NodeList.prototype.forEach = Array.prototype.forEach;
    }

    // ==================== CustomEvent Polyfill ====================
    if (typeof window.CustomEvent !== 'function') {
        window.CustomEvent = function(event, params) {
            params = params || { bubbles: false, cancelable: false, detail: undefined };
            var evt = document.createEvent('CustomEvent');
            evt.initCustomEvent(event, params.bubbles, params.cancelable, params.detail);
            return evt;
        };
        if (typeof window.Event !== 'undefined') {
            window.CustomEvent.prototype = window.Event.prototype;
        }
    }

    // ==================== requestAnimationFrame Polyfill ====================
    if (!window.requestAnimationFrame) {
        (function() {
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
            window.cancelAnimationFrame = function(id) {
                clearTimeout(id);
            };
        })();
    }

    // ==================== performance.now Polyfill ====================
    if (!window.performance) {
        window.performance = { now: function() { return Date.now(); } };
    } else if (!window.performance.now) {
        window.performance.now = function() { return Date.now(); };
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
                            url: xhr.responseURL || url,
                            headers: { get: function(name) { return xhr.getResponseHeader(name); } },
                            json: function() {
                                return new Promise(function(res, rej) {
                                    try { res(JSON.parse(xhr.responseText)); } catch (e) { rej(e); }
                                });
                            },
                            text: function() { return Promise.resolve(xhr.responseText); },
                            blob: function() { return Promise.resolve(new Blob([xhr.response])); },
                            clone: function() { return this; }
                        };
                        resolve(response);
                    };
                    xhr.onerror = function() { reject(new TypeError('Network request failed')); };
                    xhr.ontimeout = function() { reject(new TypeError('Network request timed out')); };
                    xhr.send(options.body || null);
                });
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
                var check = function() {
                    var rect = element.getBoundingClientRect();
                    if (rect.top < window.innerHeight && rect.bottom > 0) {
                        self.callback([{ isIntersecting: true, target: element, boundingClientRect: rect }]);
                    }
                };
                window.addEventListener('scroll', check);
                window.addEventListener('resize', check);
                this.elements.push({ element: element, checker: check });
                setTimeout(check, 100);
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

    // ==================== ResizeObserver Polyfill ====================
    if (typeof ResizeObserver === 'undefined') {
        (function(global) {
            global.ResizeObserver = function(callback) {
                this.callback = callback;
                this.elements = [];
            };
            ResizeObserver.prototype.observe = function(element) {
                this.elements.push(element);
            };
            ResizeObserver.prototype.unobserve = function(element) {
                var idx = this.elements.indexOf(element);
                if (idx > -1) this.elements.splice(idx, 1);
            };
            ResizeObserver.prototype.disconnect = function() { this.elements = []; };
        })(window);
    }

    // ==================== Promise.prototype.finally ====================
    if (Promise && !Promise.prototype.finally) {
        Promise.prototype.finally = function(callback) {
            var constructor = this.constructor;
            return this.then(function(value) {
                return constructor.resolve(callback()).then(function() { return value; });
            }, function(reason) {
                return constructor.resolve(callback()).then(function() { throw reason; });
            });
        };
    }

    // ==================== Block Error Reporting ====================
    window.bugsnag = { notify: function() {}, leaveBreadcrumb: function() {}, refresh: function() {}, client: { notify: function() {} } };
    window.Bugsnag = window.bugsnag;
    window.Sentry = { captureException: function() {}, captureMessage: function() {}, init: function() {} };
    window._bugsnag = window.bugsnag;
    window.__bugsnag = window.bugsnag;

})();
