/*
 * 日程調整の回答フォームの入力チェック（社員の回答画面とゲストの画面で共通。サーバーでも同じチェックをする）。
 * <form id="answerForm" data-msg-required data-msg-comment-too-long data-comment-max
 *       [data-msg-name-required data-msg-name-too-long data-name-max]>
 */
(function () {
    var form = document.getElementById('answerForm');
    if (!form) return;

    function length(text) { return Array.from(text).length; }

    function setFieldError(name, message) {
        var input = form.elements.namedItem(name);
        var feedback = form.querySelector('[data-error-for="' + name + '"]');
        if (!input || !feedback) return;
        feedback.textContent = message || '';
        input.classList.toggle('is-invalid', !!message);
    }

    form.addEventListener('submit', function (event) {
        var ok = true;
        form.querySelectorAll('[data-answer-row]').forEach(function (row) {
            var error = row.querySelector('[data-answer-error]');
            var answered = !!row.querySelector('input[type="radio"]:checked');
            error.textContent = answered ? '' : form.dataset.msgRequired;
            error.classList.toggle('d-block', !answered);
            ok = ok && answered;
        });

        var name = form.elements.namedItem('guestName');
        if (name && name.type !== 'hidden') {
            var value = name.value.trim();
            var nameError = !value ? form.dataset.msgNameRequired
                    : length(value) > parseInt(form.dataset.nameMax, 10) ? form.dataset.msgNameTooLong : '';
            setFieldError('guestName', nameError);
            ok = ok && !nameError;
        }

        var comment = form.elements.namedItem('comment');
        var tooLong = length(comment.value.trim()) > parseInt(form.dataset.commentMax, 10);
        setFieldError('comment', tooLong ? form.dataset.msgCommentTooLong : '');
        ok = ok && !tooLong;

        if (!ok) {
            event.preventDefault();
            var summary = document.getElementById('answerErrorSummary');
            if (summary) summary.classList.remove('d-none');
            var first = form.querySelector('.invalid-feedback.d-block, .is-invalid');
            if (first) first.scrollIntoView({ behavior: 'smooth', block: 'center' });
        }
    });

    // 選んだら、その行のエラーを消す
    form.addEventListener('change', function (event) {
        var row = event.target.closest('[data-answer-row]');
        if (row) row.querySelector('[data-answer-error]').classList.remove('d-block');
    });
}());

/* リンクのコピー（<button data-copy-target="input の id" data-copied="コピーしました">） */
document.querySelectorAll('[data-copy-target]').forEach(function (button) {
    button.addEventListener('click', function () {
        var input = document.getElementById(button.getAttribute('data-copy-target'));
        function done() {
            var label = button.querySelector('span') || button;
            var original = label.textContent;
            label.textContent = button.getAttribute('data-copied');
            setTimeout(function () { label.textContent = original; }, 2000);
        }
        function fallback() {
            input.select();
            document.execCommand('copy');
            done();
        }
        if (navigator.clipboard && window.isSecureContext) {
            navigator.clipboard.writeText(input.value).then(done, fallback);
        } else {
            fallback();
        }
    });
});
