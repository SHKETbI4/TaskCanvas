/**
 * Страница входа/регистрации: переключение режимов на месте, клиентская
 * проверка полей, ошибки backend текстом под соответствующей формой.
 * Ни alert(), ни перезагрузки страницы не используются.
 */
(function () {
    'use strict';

    var CALENDAR_URL = 'calendar.html';

    var MIN_PASSWORD_LENGTH = 8;

    var TITLES = {
        login: {
            title: 'Вход',
            subtitle: 'Войдите, чтобы открыть свой календарь.'
        },
        register: {
            title: 'Регистрация',
            subtitle: 'Создайте аккаунт — это займёт меньше минуты.'
        }
    };

    var elements = {
        title: document.getElementById('auth-title'),
        subtitle: document.getElementById('auth-subtitle'),
        tabs: Array.prototype.slice.call(document.querySelectorAll('.tabs__tab')),
        loginForm: document.getElementById('login-form'),
        registerForm: document.getElementById('register-form'),
        loginEmail: document.getElementById('login-email'),
        loginPassword: document.getElementById('login-password'),
        loginError: document.getElementById('login-error'),
        loginSubmit: document.getElementById('login-submit'),
        registerEmail: document.getElementById('register-email'),
        registerPassword: document.getElementById('register-password'),
        registerPasswordConfirm: document.getElementById('register-password-confirm'),
        registerError: document.getElementById('register-error'),
        loginSuccess: document.getElementById('login-success'),
        registerSubmit: document.getElementById('register-submit')
    };

    var currentMode = 'login';

    /* ---------------------------------------------------------------------
       Сообщения и состояния
       --------------------------------------------------------------------- */

    function showError(element, message) {
        element.textContent = message;
        element.hidden = false;
    }

    function clearError(element) {
        element.textContent = '';
        element.hidden = true;
    }

    function clearSuccess() {
        elements.loginSuccess.textContent = '';
        elements.loginSuccess.hidden = true;
    }

    function markInvalid(input, invalid) {
        input.classList.toggle('input--invalid', invalid);
        if (invalid) {
            input.setAttribute('aria-invalid', 'true');
        } else {
            input.removeAttribute('aria-invalid');
        }
    }

    function setBusy(button, busy, busyLabel, idleLabel) {
        button.disabled = busy;
        button.textContent = busy ? busyLabel : idleLabel;
    }

    /* ---------------------------------------------------------------------
       Переключение режимов
       --------------------------------------------------------------------- */

    /**
     * Переключает режим формы.
     *
     * @param {string} mode        'login' или 'register'
     * @param {boolean} [focusTab] оставить фокус на активной вкладке (стрелки
     *                             клавиатуры), иначе — перейти к первому полю
     */
    function setMode(mode, focusTab) {
        currentMode = mode === 'register' ? 'register' : 'login';

        elements.tabs.forEach(function (tab) {
            var selected = tab.dataset.mode === currentMode;
            tab.setAttribute('aria-selected', String(selected));
            tab.tabIndex = selected ? 0 : -1;
        });

        var isLogin = currentMode === 'login';
        elements.loginForm.hidden = !isLogin;
        elements.registerForm.hidden = isLogin;

        elements.title.textContent = TITLES[currentMode].title;
        elements.subtitle.textContent = TITLES[currentMode].subtitle;

        clearError(elements.loginError);
        clearError(elements.registerError);
        clearSuccess();

        [elements.loginEmail, elements.loginPassword,
            elements.registerEmail, elements.registerPassword,
            elements.registerPasswordConfirm].forEach(function (input) {
            markInvalid(input, false);
        });

        if (focusTab) {
            var activeTab = elements.tabs.filter(function (tab) {
                return tab.dataset.mode === currentMode;
            })[0];
            if (activeTab) {
                activeTab.focus();
            }
            return;
        }

        var focusTarget = isLogin ? elements.loginEmail : elements.registerEmail;
        focusTarget.focus();
    }

    /* ---------------------------------------------------------------------
       Логика входа
       --------------------------------------------------------------------- */

    function handleLogin(event) {
        event.preventDefault();

        clearError(elements.loginError);
        clearSuccess();
        markInvalid(elements.loginEmail, false);
        markInvalid(elements.loginPassword, false);

        var email = elements.loginEmail.value.trim();
        var password = elements.loginPassword.value;

        if (!email) {
            markInvalid(elements.loginEmail, true);
            showError(elements.loginError, 'Укажите email.');
            elements.loginEmail.focus();
            return;
        }
        if (!password) {
            markInvalid(elements.loginPassword, true);
            showError(elements.loginError, 'Укажите пароль.');
            elements.loginPassword.focus();
            return;
        }

        setBusy(elements.loginSubmit, true, 'Входим…', 'Войти');

        apiPost('/auth/login', { email: email, password: password })
            .then(function () {
                window.location.replace(CALENDAR_URL);
            })
            .catch(function (error) {
                setBusy(elements.loginSubmit, false, 'Входим…', 'Войти');
                if (error.status === 401) {
                    // UNAUTHORIZED: неверная пара email/пароль.
                    markInvalid(elements.loginEmail, true);
                    markInvalid(elements.loginPassword, true);
                }
                showError(elements.loginError, error.message);
            });
    }

    /* ---------------------------------------------------------------------
       Логика регистрации
       --------------------------------------------------------------------- */

    function handleRegister(event) {
        event.preventDefault();

        clearError(elements.registerError);
        clearSuccess();
        markInvalid(elements.registerEmail, false);
        markInvalid(elements.registerPassword, false);
        markInvalid(elements.registerPasswordConfirm, false);

        var email = elements.registerEmail.value.trim();
        var password = elements.registerPassword.value;
        var passwordConfirm = elements.registerPasswordConfirm.value;

        if (!email) {
            markInvalid(elements.registerEmail, true);
            showError(elements.registerError, 'Укажите email.');
            elements.registerEmail.focus();
            return;
        }
        if (password.length < MIN_PASSWORD_LENGTH) {
            markInvalid(elements.registerPassword, true);
            showError(elements.registerError,
                'Пароль должен содержать минимум ' + MIN_PASSWORD_LENGTH + ' символов.');
            elements.registerPassword.focus();
            return;
        }
        if (password !== passwordConfirm) {
            // Сверка подтверждения выполняется на клиенте, до запроса к API.
            markInvalid(elements.registerPasswordConfirm, true);
            showError(elements.registerError, 'Пароли не совпадают.');
            elements.registerPasswordConfirm.focus();
            return;
        }

        setBusy(elements.registerSubmit, true, 'Регистрируем…', 'Зарегистрироваться');

        apiPost('/auth/register', { email: email, password: password })
            .then(function () {
                setBusy(elements.registerSubmit, false, 'Регистрируем…', 'Зарегистрироваться');

                // Автоматически не логиним: возвращаем на форму входа.
                elements.registerForm.reset();
                elements.loginEmail.value = email;
                setMode('login');
                showSuccess('Регистрация прошла успешно, войдите');
                elements.loginPassword.focus();
            })
            .catch(function (error) {
                setBusy(elements.registerSubmit, false, 'Регистрируем…', 'Зарегистрироваться');
                if (error.code === 'CONFLICT') {
                    markInvalid(elements.registerEmail, true);
                }
                showError(elements.registerError, error.message);
            });
    }

    function showSuccess(message) {
        elements.loginSuccess.textContent = message;
        elements.loginSuccess.hidden = false;
    }

    /* ---------------------------------------------------------------------
       Инициализация
       --------------------------------------------------------------------- */

    elements.tabs.forEach(function (tab) {
        tab.addEventListener('click', function () {
            setMode(tab.dataset.mode);
        });

        // Управление вкладками с клавиатуры: стрелки влево/вправо.
        tab.addEventListener('keydown', function (event) {
            if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') {
                return;
            }
            event.preventDefault();
            var index = elements.tabs.indexOf(tab);
            var offset = event.key === 'ArrowRight' ? 1 : -1;
            var next = elements.tabs[(index + offset + elements.tabs.length) % elements.tabs.length];
            setMode(next.dataset.mode, true);
        });
    });

    document.getElementById('login-to-register').addEventListener('click', function (event) {
        event.preventDefault();
        setMode('register');
    });

    document.getElementById('register-to-login').addEventListener('click', function (event) {
        event.preventDefault();
        setMode('login');
    });

    elements.loginForm.addEventListener('submit', handleLogin);
    elements.registerForm.addEventListener('submit', handleRegister);

    [elements.loginEmail, elements.loginPassword].forEach(function (input) {
        input.addEventListener('input', function () {
            markInvalid(input, false);
            clearError(elements.loginError);
        });
    });

    [elements.registerEmail, elements.registerPassword, elements.registerPasswordConfirm]
        .forEach(function (input) {
            input.addEventListener('input', function () {
                markInvalid(input, false);
                clearError(elements.registerError);
            });
        });

    // Режим можно задать ссылкой: auth.html#register открывает регистрацию.
    setMode(window.location.hash === '#register' ? 'register' : 'login');
})();