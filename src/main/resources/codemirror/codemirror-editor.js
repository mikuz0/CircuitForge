/**
 * CodeMirror Editor Bridge
 * Интеграция CodeMirror с JavaFX через WebView
 */

var editor;

/**
 * Пересчитать размер CodeMirror при изменении контейнера
 */
window.addEventListener('resize', function() {
    if (editor) {
        editor.refresh();
    }
});

/**
 * Toolbar: Сохранить
 */
function doSave() {
    if (editor) {
        window.java.call('save');
    }
}

/**
 * Toolbar: Форматировать
 */
function doFormat() {
    if (editor) {
        formatCode();
    }
}

/**
 * Toolbar: Найти
 */
function doFind() {
    if (editor) {
        CodeMirror.commands.find(editor);
    }
}

/**
 * Toolbar: Заменить
 */
function doReplace() {
    if (editor) {
        CodeMirror.commands.replace(editor);
    }
}

/**
 * Инициализация CodeMirror
 * @param {Object} options - Опции конфигурации
 */
function initializeEditor(options) {
    var textarea = document.getElementById("editor");
    editor = CodeMirror.fromTextArea(textarea, Object.assign({
        lineNumbers: true,
        autoCloseBrackets: true,
        autoCloseTags: true,
        matchBrackets: true,
        matchTags: true,
        indentUnit: 4,
        tabSize: 4,
        indentWithTabs: false,
        lineWrapping: true,
        theme: 'default',
        styleActiveLine: true,
        highlightMatchingTags: true,
        scrollPastEnd: true,
        foldGutter: true,
        gutters: ['CodeMirror-linenumbers', 'CodeMirror-foldgutter'],
        extraKeys: {
            "Ctrl-Space": "autocomplete",
            "Ctrl-F": "find",
            "Ctrl-H": "replace",
            "Ctrl-G": "jumpToLine",
            "Ctrl-/": "toggleComment",
            "Ctrl-S": function(cm) {
                // Отправка сообщения в JavaFX при сохранении
                window.java.call("save");
            },
            "Tab": function(cm) {
                if (cm.somethingSelected()) {
                    cm.indentSelection("add");
                } else {
                    cm.replaceSelection("    ", "end");
                }
            },
            "Shift-Tab": function(cm) {
                cm.indentSelection("subtract");
            }
        }
    }, options));

    // Auto-completion при вводе
    editor.on("inputRead", function(cm, change) {
        if (change.text[0] && /[^\s]/.test(change.text[0])) {
            cm.showHint({
                hint: CodeMirror.hint.anyWord,
                completeSingle: false
            });
        }
    });
}

/**
 * Получить текущий контент редактора
 * @returns {string} Контент редактора
 */
function getCode() {
    return editor ? editor.getValue() : '';
}

/**
 * Установить контент редактора
 * @param {string} content - Новый контент
 */
function setCode(content) {
    if (editor) {
        editor.setValue(content);
        editor.clearHistory();
    }
}

/**
 * Переключить режим подсветки синтаксиса
 * @param {string} mode - MIME тип (application/json, xml, etc.)
 */
function setMode(mode) {
    if (editor) {
        editor.setOption('mode', mode);
    }
}

/**
 * Форматировать код
 */
function formatCode() {
    if (!editor) return;
    var mode = editor.getOption('mode');
    var content = editor.getValue();

    if (mode === 'application/json' || mode === 'javascript') {
        try {
            var parsed = JSON.parse(content);
            editor.setValue(JSON.stringify(parsed, null, 4));
        } catch (e) {
            // Неверный JSON, оставляем как есть
        }
    } else if (mode === 'xml' || mode === 'application/xml') {
        formatXML();
    }
}

/**
 * Форматировать XML код
 */
function formatXML() {
    var cm = editor;
    var doc = cm.getValue();
    var formatted = '';
    var indent = '';
    var TAB = '    ';
    var newline = '\n';
    var reg = /(>)(<)(\/*)/g;

    doc = doc.replace(reg, '$1' + newline + '$2$3');
    var arr = doc.split(newline);

    arr.forEach(function(node) {
        var indent0 = node.match(/^\s*/)[0].length;
        var indent1 = 0;
        var output = '';

        if (node.match(/<\/.+>/)) {
            indent0--;
        }

        if (node.match(/<.+[^\/]>.*$/)) {
            indent1 = indent0;
        }

        for (var i = 0; i < indent0; i++) {
            output += TAB;
        }
        output += node.trim();
        formatted += output + newline;

        indent = TAB.repeat(indent1);
    });

    cm.setValue(formatted.trim());
}

/**
 * Подсветить строку и прокрутить к ней
 * @param {number} lineNumber - Номер строки (0-based)
 */
function highlightLine(lineNumber) {
    if (editor && lineNumber >= 0) {
        editor.scrollIntoView({ line: lineNumber, ch: 0 }, 50);
    }
}

/**
 * UTF-8 safe Base64 decode для multi-byte символов (кириллица и т.д.)
 * JavaScript's native atob() только Latin-1 (single-byte) символы.
 * Эта функция декодирует в байты и использует TextDecoder для UTF-8.
 * @param {string} base64 - Base64 encoded строка
 * @returns {string} Decoded UTF-8 строка
 */
function atobUTF8(base64) {
    var binary = atob(base64);
    var bytes = new Uint8Array(binary.length);
    for (var i = 0; i < binary.length; i++) {
        bytes[i] = binary.charCodeAt(i);
    }
    var result = new TextDecoder('utf-8').decode(bytes);
    return result;
}
