// SPDX-License-Identifier: GPL-3.0-only
package org.libreletter.keyboard;

import android.Manifest;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.icu.text.BreakIterator;
import android.inputmethodservice.InputMethodService;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.LocaleSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public final class KeyboardService extends InputMethodService {
    private static final String[][] SYMBOLS = {
        {"! ? @ # % & * + = −", "( ) [ ] { } \" ' : ;", ". , - _ / \\ | … —"},
        {"$ € £ ¥ ₽ ₴ ₺ ¢ ₩ ₹ ₿", "< > ≤ ≥ ≠ ≈ ± × ÷ √ ∞", "^ ~ ` ° → ← ↑ ↓"},
        {"« » „ “ ” ‘ ’ – ¿ ¡", "© ® ™ § ¶ № † ‡ • ·", "✓ ★ ☆ ♥ ♫ ☀ ☁ ☺"},
        {"ъ х ж э б ю", "😀 👍 🎉 🔥", ""}
    };
    private static final String[] DIGIT_NAMES_RU = {"ноль", "один", "два", "три", "четыре", "пять",
        "шесть", "семь", "восемь", "девять"};
    private static final String[] DIGIT_NAMES_EN = {"zero", "one", "two", "three", "four", "five",
        "six", "seven", "eight", "nine"};

    private KeyboardPreferences prefs;
    private KeyboardPreferences.Theme theme;
    private KeyboardPreferences.Layout layout;
    private KeyboardRoot root;
    private LinearLayout panel;
    private PopupWindow preview;
    private final android.os.Handler previewHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable hidePreview = this::dismissPreview;
    private Button previewKey;
    private Button shiftKey;
    private Button voiceKey;
    private TextView typedStatus;
    private final android.os.Handler echoHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.text.SpannableStringBuilder pendingEcho = new android.text.SpannableStringBuilder();
    private final Runnable publishEcho = this::publishTypedStatus;
    private static final String CHARACTER_KEY = "character";
    private static final View.AccessibilityDelegate CHARACTER_ACCESSIBILITY = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(view, info);
            info.setClassName(View.class.getName());
        }

        @Override public void onInitializeAccessibilityEvent(View view, AccessibilityEvent event) {
            super.onInitializeAccessibilityEvent(view, event);
            event.setClassName(View.class.getName());
        }
    };
    private AccessibilityManager accessibility;
    private android.os.Vibrator vibrator;
    private boolean hasVibrator;
    private boolean hasAmplitudeControl;
    private SpeechRecognizer recognizer;
    private final List<Letter> letters = new ArrayList<>();
    private int page = -1;
    private boolean numeric;
    private int rowHeight;
    private int width;
    private boolean shifted;
    private boolean locked;
    private boolean manualShift;
    private final Runnable refreshSentenceCase = this::updateSentenceCase;
    private record Letter(Button button, String value) {}

    private final SharedPreferences.OnSharedPreferenceChangeListener settingsChanged = (values, name) -> {
        if ("current".equals(name) || root == null || !isInputViewShown()) return;
        if ("voice".equals(name) || "layouts".equals(name)) stopVoice();
        if (!values.getBoolean("caps_lock", true)) locked = false;
        if ("auto_capitalize".equals(name)) updateSentenceCase();
        redraw(null, null);
    };

    @Override public void onCreate() {
        super.onCreate();
        prefs = new KeyboardPreferences(this);
        accessibility = getSystemService(AccessibilityManager.class);
        vibrator = getSystemService(android.os.VibratorManager.class).getDefaultVibrator();
        hasVibrator = vibrator.hasVibrator();
        hasAmplitudeControl = vibrator.hasAmplitudeControl();
        prefs.values.registerOnSharedPreferenceChangeListener(settingsChanged);
    }

    @Override public View onCreateInputView() {
        root = new KeyboardRoot();
        redraw(null, null);
        return root;
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        if (root != null) root.refreshNavigationBar();
    }

    private final class KeyboardRoot extends FrameLayout {
        private final int[] screenLocation = new int[2];
        private final ViewTreeObserver.OnPreDrawListener navigationLayout = this::applyNavigationPadding;
        private int displayBottom;
        private int navigationBarHeight;

        KeyboardRoot() {
            super(KeyboardService.this);
            setOnApplyWindowInsetsListener((view, insets) -> {
                readNavigationBar(insets);
                return insets;
            });
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            getViewTreeObserver().addOnPreDrawListener(navigationLayout);
            refreshNavigationBar();
        }

        @Override protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnPreDrawListener(navigationLayout);
            super.onDetachedFromWindow();
        }

        private void refreshNavigationBar() {
            if (!isAttachedToWindow()) return;
            readNavigationBar(getRootWindowInsets());
            requestApplyInsets();
        }

        private void readNavigationBar(WindowInsets insets) {
            // Full display metrics are available even before the IME receives its own insets.
            var metrics = getContext().getSystemService(WindowManager.class).getMaximumWindowMetrics();
            displayBottom = metrics.getBounds().bottom;
            navigationBarHeight = Math.max(navigationBottom(metrics.getWindowInsets()),
                Math.max(navigationBottom(getRootWindowInsets()), navigationBottom(insets)));
        }

        private boolean applyNavigationPadding() {
            getLocationOnScreen(screenLocation);
            int rootBottom = screenLocation[1] + getHeight();
            int navigationBarTop = displayBottom - navigationBarHeight;
            // The platform can already position the IME above the navigation bar.
            int overlap = Math.max(0, Math.min(navigationBarHeight, rootBottom - navigationBarTop));
            if (getPaddingBottom() == overlap) return true;
            setPadding(0, 0, 0, overlap);
            return false;
        }

        @Override protected boolean dispatchHoverEvent(MotionEvent event) {
            Button lifted = null;
            if (event.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT &&
                event.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN) &&
                prefs.values.getBoolean("lift_to_type", false) &&
                accessibility.isTouchExplorationEnabled()) {
                Button candidate = keyAt(event.getX(), event.getY());
                if (candidate != null && CHARACTER_KEY.equals(candidate.getTag())) lifted = candidate;
            }
            boolean handled = super.dispatchHoverEvent(event);
            return (lifted != null && lifted.performClick()) || handled;
        }
    }

    private static int navigationBottom(WindowInsets insets) {
        return insets == null ? 0 : insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (!restarting || privateField()) clearTypedStatus();
        stopVoice();
        if (!restarting) {

            shifted = false;
            locked = false;
            manualShift = false;
        }
        updateSentenceCase(true);
        if (root != null) redraw(null, null);
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int newStart, int newEnd,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, candidatesStart, candidatesEnd);
        if (oldStart != newStart || oldEnd != newEnd) scheduleSentenceCase(90);
    }

    @Override public void onFinishInputView(boolean finishing) {
        echoHandler.removeCallbacks(refreshSentenceCase);
        if (page >= 0) {
            page = -1;
            numeric = false;
        }
        clearTypedStatus();
        dismissPreview();
        stopVoice();
        super.onFinishInputView(finishing);
    }

    @Override public void onDestroy() {
        echoHandler.removeCallbacks(refreshSentenceCase);
        clearTypedStatus();
        prefs.values.unregisterOnSharedPreferenceChangeListener(settingsChanged);
        dismissPreview();
        stopVoice();
        super.onDestroy();
    }

    // Restore the focused control only when a user action replaces that control.
    @android.annotation.SuppressLint("AccessibilityFocus")
    private void redraw(Button oldButton, String restoreTag) {
        boolean accessibilityFocus = oldButton != null && oldButton.createAccessibilityNodeInfo().isAccessibilityFocused();
        boolean keyboardFocus = oldButton != null && oldButton.hasFocus();
        dismissPreview();
        root.removeAllViews();
        letters.clear();
        shiftKey = null;
        theme = prefs.theme();
        String current = prefs.values.getString("current", "en");
        List<KeyboardPreferences.Layout> enabled = prefs.enabled();
        layout = enabled.stream().filter(candidate -> candidate.code().equals(current))
            .findFirst().orElse(enabled.get(0));

        var configuration = getResources().getConfiguration();
        int scale = prefs.values.getInt("scale", 100);
        int height = prefs.values.getInt("height", 310);
        int availableWidth = getMaxWidth();
        if (availableWidth <= 0) availableWidth = dp(configuration.screenWidthDp);
        width = Math.min(availableWidth, Math.round(Math.min(availableWidth, dp(760)) * scale / 100f));
        rowHeight = Math.max(dp(24), Math.min(dp(height) * scale / 100,
            dp(configuration.screenHeightDp) * 2 / 3) / 6);

        root.setBackgroundColor(theme.background());
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(2), dp(2), dp(2), dp(2));
        root.addView(panel, new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL));

        LinearLayout toolbar = row();
        toolbar.getLayoutParams().height = Math.max(dp(24), Math.round(rowHeight * 0.72f));
        toolbar.setGravity(Gravity.END);
        typedStatus = new TextView(this);
        typedStatus.setSingleLine();
        typedStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        typedStatus.setGravity(Gravity.CENTER);
        typedStatus.setTextColor(theme.text());
        typedStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        toolbar.addView(typedStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        toolbarKey(toolbar, R.drawable.ic_copy, t("Копировать", "Copy"), () -> editorAction(android.R.id.copy));
        toolbarKey(toolbar, R.drawable.ic_paste, t("Вставить", "Paste"), () -> editorAction(android.R.id.paste));
        toolbarKey(toolbar, R.drawable.ic_select, t("Выделить всё", "Select all"),
            () -> editorAction(android.R.id.selectAll));
        voiceKey = toolbarKey(toolbar, R.drawable.ic_microphone, t("Голосовой ввод", "Voice input"), this::toggleVoice);
        updateVoiceKey();

        LinearLayout numbers = row();
        if (numeric) addDigits(numbers, "123");
        else {
            if (layout.code().equals("ru")) letter(numbers, "ё", 1);
            addDigits(numbers, "1234567890");
        }

        LinearLayout first = row();
        LinearLayout second = row();
        LinearLayout third = row();
        float deleteWeight = 1.45f;
        float enterWeight = 0f;
        if (numeric) {
            addDigits(first, "456");
            addDigits(second, "789");
            character(third, "*", symbolName("*"), 1, false);
            addDigits(third, "0");
            character(third, "#", symbolName("#"), 1, false);
        } else if (page < 0) {
            float step = (width - dp(4)) / (Math.max(layout.first().length(),
                Math.max(layout.second().length(), layout.third().length())) + 2f);
            float firstOffset = dp(prefs.rowOffset(layout.code(), 1, 0)) / step + .65f;
            float secondOffset = Math.max(firstOffset + .15f, dp(prefs.rowOffset(layout.code(), 2, 0)) / step + .80f);
            float thirdOffset = Math.max(secondOffset + .35f, dp(prefs.rowOffset(layout.code(), 3, 0)) / step + 1.15f);
            float columns = Math.max(firstOffset + layout.first().length(),
                Math.max(secondOffset + layout.second().length(), thirdOffset + layout.third().length() + 1f));
            first.setWeightSum(columns);
            second.setWeightSum(columns);
            third.setWeightSum(columns);
            float remaining = columns - thirdOffset - layout.third().length();
            deleteWeight = Math.min(1.6f, remaining);
            enterWeight = deleteWeight / columns;
            spacer(first, firstOffset);
            addLetters(first, layout.first());
            spacer(second, secondOffset);
            addLetters(second, layout.second());
            shiftKey = action(third, "⇧", t("Регистр", "Shift"), "shift", thirdOffset, this::shift);
            if (prefs.values.getBoolean("caps_lock", true)) {
                shiftKey.setOnLongClickListener(view -> {
                    locked = !locked;
                    shifted = locked;
                    manualShift = true;
                    updateShift();
                    return true;
                });
                shiftKey.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                    @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(view, info);
                        info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            AccessibilityNodeInfo.ACTION_LONG_CLICK, t("Закрепить или снять Shift", "Toggle Caps Lock")));
                    }
                });
            }
            addLetters(third, layout.third());
            if (remaining > deleteWeight) spacer(third, remaining - deleteWeight);
        } else {
            addSymbols(first, SYMBOLS[page][0]);
            addSymbols(second, SYMBOLS[page][1]);
            action(third, (page + 1) + "/" + SYMBOLS.length, t("Следующая страница символов", "Next symbol page"),
                "shift", 1.45f, button -> {
                    page = (page + 1) % SYMBOLS.length;
                    redraw(button, "shift");
                });
            addSymbols(third, SYMBOLS[page][2]);
        }
        if (!numeric) backspaceKey(third, deleteWeight);

        LinearLayout last = row();
        float edgeWeight = 1.45f / (1f + (page < 0 ? layout.third().length() : (SYMBOLS[page][2].isEmpty() ? 0 : SYMBOLS[page][2].split(" ").length)) + 1.9f);
        float spacerWeight = 1f - edgeWeight - (enterWeight > 0 ? enterWeight : edgeWeight);
        action(last, page < 0 ? "#+=" : t("АБВ", "ABC"),
            page < 0 ? t("Дополнительные символы", "Symbols") : t("Буквы", "Letters"),
            "symbols", edgeWeight, button -> {
                numeric = false;
                page = page < 0 ? 0 : -1;
                redraw(button, "symbols");
            });
        action(last, layout.code().toUpperCase(java.util.Locale.ROOT),
            t("Сменить язык. Сейчас ", "Switch language. Current layout: ") + layout.name(),
            "language", spacerWeight * .18f, this::nextLayout);
        action(last, numeric ? t("АБВ", "ABC") : "123", numeric ? t("Буквы", "Letters") :
            t("Цифровой блок", "Number pad"), "numeric", spacerWeight * .14f, button -> {
                numeric = !numeric;
                redraw(button, "numeric");
            });
        if (numeric) backspaceKey(last, spacerWeight * .11f);
        action(last, t("Пробел", "Space"), t("Пробел", "Space"), CHARACTER_KEY, spacerWeight * .46f,
            button -> commitKey(button, " "));
        if (!numeric) character(last, ",", symbolName(","), spacerWeight * .11f, false);
        character(last, ".", symbolName("."), spacerWeight * .11f, false);
        Button enterKey = action(last, "↵", enterLabel(), "enter", enterWeight > 0 ? enterWeight : edgeWeight, button -> enter());
        GradientDrawable enterBackground = keyBackground();
        if (prefs.highContrast()) {
            enterBackground.setStroke(dp(3), theme.border());
        } else {
            enterBackground.setColor(prefs.values.getInt("enter_color", 0xff315a8c));
        }
        setKeyBackground(enterKey, enterBackground);

        updateShift();
        if (restoreTag != null) {
            View replacement = root.findViewWithTag(restoreTag);
            if (keyboardFocus) replacement.requestFocus();
            if (accessibilityFocus) replacement.post(() ->
                replacement.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
        }
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight));
        return row;
    }

    private Button toolbarKey(LinearLayout row, int icon, String name, Runnable action) {
        IconButton key = new IconButton();
        configureKey(key, "", name);
        setToolbarIcon(key, icon);
        key.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE);
        key.setTextSize(22);
        key.setMaxLines(1);
        key.setPadding(dp(2), 0, dp(2), 0);
        addKey(row, key, new LinearLayout.LayoutParams(Math.min(dp(52), width / 5), ViewGroup.LayoutParams.MATCH_PARENT));
        key.setOnClickListener(view -> { haptic(key); action.run(); });
        return key;
    }

    private void setToolbarIcon(Button key, int icon) {
        android.graphics.drawable.Drawable drawable = getDrawable(icon).mutate();
        drawable.setTint(theme.text());
        ((IconButton) key).icon = drawable;
        key.invalidate();
    }

    private final class IconButton extends Button {
        private android.graphics.drawable.Drawable icon;

        IconButton() { super(KeyboardService.this); }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (icon == null) return;
            int size = Math.max(0, Math.min(dp(20), Math.min(getWidth(), getHeight()) - dp(6)));
            int left = (getWidth() - size) / 2;
            int top = (getHeight() - size) / 2;
            icon.setBounds(left, top, left + size, top + size);
            icon.draw(canvas);
        }
    }

    private Button action(LinearLayout row, String text, String name, String tag, float weight,
                          java.util.function.Consumer<Button> action) {
        Button key = weightedKey(row, text, name, weight);
        key.setTag(tag);
        if (CHARACTER_KEY.equals(tag)) key.setAccessibilityDelegate(CHARACTER_ACCESSIBILITY);
        key.setOnClickListener(view -> { haptic(key); action.accept(key); });
        return key;
    }

    private void spacer(LinearLayout row, float weight) {
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, weight));
    }

    private Button keyAt(float x, float y) {
        for (int i = 0; i < panel.getChildCount(); i++) {
            LinearLayout row = (LinearLayout) panel.getChildAt(i);
            float rowX = x - panel.getLeft() - row.getLeft();
            float rowY = y - panel.getTop() - row.getTop();
            if (rowY < 0 || rowY >= row.getHeight()) continue;
            for (int j = 0; j < row.getChildCount(); j++) {
                if (row.getChildAt(j) instanceof Button key && rowX >= key.getLeft() &&
                    rowX < key.getRight() && rowY >= key.getTop() && rowY < key.getBottom()) return key;
            }
        }
        return null;
    }

    private void addDigits(LinearLayout row, String digits) {
        for (char digit : digits.toCharArray()) {
            String name = (prefs.ru() ? DIGIT_NAMES_RU : DIGIT_NAMES_EN)[digit - '0'];
            character(row, Character.toString(digit), name, 1, false);
        }
    }

    private void addLetters(LinearLayout row, String values) {
        values.codePoints().forEach(code -> letter(row, Character.toString(code), 1));
    }

    private void addSymbols(LinearLayout row, String values) {
        if (values.isEmpty()) return;
        for (String symbol : values.split(" ")) character(row, symbol, symbolName(symbol), 1, false);
    }

    private String symbolName(String symbol) {
        return switch (symbol) {
            case "!" -> t("Восклицательный знак", "Exclamation mark");
            case "?" -> t("Вопросительный знак", "Question mark");
            case "@" -> t("Собака, знак адреса", "At sign");
            case "#" -> t("Решётка", "Number sign");
            case "%" -> t("Процент", "Percent sign");
            case "&" -> t("Амперсанд", "Ampersand");
            case "*" -> t("Звёздочка", "Asterisk");
            case "+" -> t("Плюс", "Plus sign");
            case "=" -> t("Знак равенства", "Equals sign");
            case "−" -> t("Минус", "Minus sign");
            case "(" -> t("Открывающая круглая скобка", "Opening parenthesis");
            case ")" -> t("Закрывающая круглая скобка", "Closing parenthesis");
            case "[" -> t("Открывающая квадратная скобка", "Opening square bracket");
            case "]" -> t("Закрывающая квадратная скобка", "Closing square bracket");
            case "{" -> t("Открывающая фигурная скобка", "Opening brace");
            case "}" -> t("Закрывающая фигурная скобка", "Closing brace");
            case "\"" -> t("Двойная кавычка", "Double quote");
            case "'" -> t("Апостроф", "Apostrophe");
            case ":" -> t("Двоеточие", "Colon");
            case ";" -> t("Точка с запятой", "Semicolon");
            case "." -> t("Точка", "Period");
            case "," -> t("Запятая", "Comma");
            case "-" -> t("Дефис", "Hyphen");
            case "_" -> t("Нижнее подчёркивание", "Underscore");
            case "/" -> t("Косая черта", "Slash");
            case "\\" -> t("Обратная косая черта", "Backslash");
            case "|" -> t("Вертикальная черта", "Vertical bar");
            case "…" -> t("Многоточие", "Ellipsis");
            case "—" -> t("Длинное тире", "Em dash");
            case "$" -> t("Знак доллара", "Dollar sign");
            case "€" -> t("Знак евро", "Euro sign");
            case "£" -> t("Знак фунта", "Pound sign");
            case "¥" -> t("Знак иены", "Yen sign");
            case "₽" -> t("Знак рубля", "Ruble sign");
            case "₴" -> t("Знак гривны", "Hryvnia sign");
            case "₺" -> t("Знак турецкой лиры", "Turkish lira sign");
            case "¢" -> t("Знак цента", "Cent sign");
            case "₩" -> t("Знак воны", "Won sign");
            case "₹" -> t("Знак индийской рупии", "Indian rupee sign");
            case "₿" -> t("Знак биткоина", "Bitcoin sign");
            case "<" -> t("Знак меньше", "Less-than sign");
            case ">" -> t("Знак больше", "Greater-than sign");
            case "≤" -> t("Меньше или равно", "Less than or equal to");
            case "≥" -> t("Больше или равно", "Greater than or equal to");
            case "≠" -> t("Не равно", "Not equal to");
            case "≈" -> t("Приблизительно равно", "Approximately equal to");
            case "±" -> t("Плюс-минус", "Plus or minus");
            case "×" -> t("Знак умножения", "Multiplication sign");
            case "÷" -> t("Знак деления", "Division sign");
            case "√" -> t("Квадратный корень", "Square root");
            case "∞" -> t("Бесконечность", "Infinity");
            case "^" -> t("Крышечка", "Caret");
            case "~" -> t("Тильда", "Tilde");
            case "`" -> t("Обратная кавычка", "Backtick");
            case "°" -> t("Знак градуса", "Degree sign");
            case "→" -> t("Стрелка вправо", "Right arrow");
            case "←" -> t("Стрелка влево", "Left arrow");
            case "↑" -> t("Стрелка вверх", "Up arrow");
            case "↓" -> t("Стрелка вниз", "Down arrow");
            case "«" -> t("Открывающая кавычка-ёлочка", "Opening angle quote");
            case "»" -> t("Закрывающая кавычка-ёлочка", "Closing angle quote");
            case "„" -> t("Нижняя двойная кавычка", "Low double quote");
            case "“" -> t("Открывающая английская двойная кавычка", "Opening curly double quote");
            case "”" -> t("Закрывающая английская двойная кавычка", "Closing curly double quote");
            case "‘" -> t("Открывающая одинарная кавычка", "Opening curly single quote");
            case "’" -> t("Закрывающая одинарная кавычка", "Closing curly single quote");
            case "–" -> t("Короткое тире", "En dash");
            case "¿" -> t("Перевёрнутый вопросительный знак", "Inverted question mark");
            case "¡" -> t("Перевёрнутый восклицательный знак", "Inverted exclamation mark");
            case "©" -> t("Знак авторского права", "Copyright sign");
            case "®" -> t("Знак зарегистрированной марки", "Registered trademark sign");
            case "™" -> t("Знак товарного знака", "Trademark sign");
            case "§" -> t("Знак параграфа", "Section sign");
            case "¶" -> t("Знак абзаца", "Paragraph sign");
            case "№" -> t("Знак номера", "Numero sign");
            case "†" -> t("Типографский крестик", "Dagger");
            case "‡" -> t("Двойной типографский крестик", "Double dagger");
            case "•" -> t("Маркер списка", "Bullet");
            case "·" -> t("Средняя точка", "Middle dot");
            case "✓" -> t("Галочка", "Check mark");
            case "★" -> t("Закрашенная звезда", "Filled star");
            case "☆" -> t("Контурная звезда", "Outline star");
            case "♥" -> t("Сердце", "Heart");
            case "♫" -> t("Две ноты", "Two musical notes");
            case "☀" -> t("Солнце", "Sun");
            case "☁" -> t("Облако", "Cloud");
            case "☺" -> t("Улыбающееся лицо", "Smiling face");
            case "ъ" -> t("Твёрдый знак", "Cyrillic hard sign");
            case "х" -> t("Буква ха", "Cyrillic kha");
            case "ж" -> t("Буква жэ", "Cyrillic zhe");
            case "э" -> t("Буква э", "Cyrillic e");
            case "б" -> t("Буква бэ", "Cyrillic be");
            case "ю" -> t("Буква ю", "Cyrillic yu");
            case "😀" -> t("Широкая улыбка", "Grinning face");
            case "👍" -> t("Большой палец вверх", "Thumbs up");
            case "🎉" -> t("Хлопушка с конфетти", "Party popper");
            case "🔥" -> t("Огонь", "Fire");
            default -> symbol;
        };
    }

    private void letter(LinearLayout row, String letter, float weight) {
        Button key = character(row, letter, letter, weight, true);
        letters.add(new Letter(key, letter));
    }

    // Native Button still handles ordinary touches and all accessibility actions.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private Button character(LinearLayout row, String text, String name, float weight, boolean letter) {
        Button key = weightedKey(row, text, name, weight);
        key.setTag(CHARACTER_KEY);
        key.setAccessibilityDelegate(CHARACTER_ACCESSIBILITY);
        if (letter) {
            key.setTextLocale(layout.locale());
            key.setContentDescription("");
        }
        key.setOnClickListener(view -> {
            haptic(key);
            String value = letter ? displayed(text) : text;
            if (commitKey(key, value) && letter && !locked) {
                manualShift = false;
                if (shifted) {
                    shifted = false;
                    updateShift();
                }
            }
        });
        key.setOnTouchListener((view, event) -> {
            if (accessibility.isTouchExplorationEnabled()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN && prefs.values.getBoolean("preview", true)) {
                showPreview(key);
            } else if (action == MotionEvent.ACTION_UP) {
                Button corrected = letter ? correctedLetter(row, key, event) : null;
                if (corrected != null) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    key.onTouchEvent(cancel);
                    cancel.recycle();
                    if (previewKey == key) showPreview(corrected);
                    hidePreviewSoon(corrected);
                    corrected.performClick();
                    return true;
                }
                hidePreviewSoon(key);
            } else if (action == MotionEvent.ACTION_CANCEL && previewKey == key) {
                dismissPreview();
            }
            return false;
        });
        return key;
    }

    private Button correctedLetter(LinearLayout row, Button original, MotionEvent event) {
        if (event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return null;
        float x = event.getX();
        if (x >= 0 && x < original.getWidth()) return null;
        float rowX = original.getLeft() + x;
        float rowY = original.getTop() + event.getY();
        if (rowY < 0 || rowY >= row.getHeight()) return null;
        int originalIndex = row.indexOfChild(original);
        View neighbor = row.getChildAt(originalIndex + (x < 0 ? -1 : 1));
        if (!(neighbor instanceof Button key) || !CHARACTER_KEY.equals(key.getTag())) return null;
        int margin = Math.max(dp(3), key.getWidth() / 5);
        return rowX >= key.getLeft() + margin && rowX < key.getRight() - margin ? key : null;
    }

    private void hidePreviewSoon(Button key) {
        if (previewKey != key) return;
        previewHandler.removeCallbacks(hidePreview);
        previewHandler.postDelayed(hidePreview, 160);
    }

    private Button weightedKey(LinearLayout row, String text, String name, float weight) {
        Button key = newKey(text, name);
        addKey(row, key, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight));
        return key;
    }

    private Button newKey(String text, String name) {
        Button key = new Button(this);
        configureKey(key, text, name);
        return key;
    }

    private void configureKey(Button key, String text, String name) {
        key.setText(text);
        key.setContentDescription(name);
        key.setAllCaps(false);
        key.setMinWidth(0);
        key.setMinimumWidth(0);
        key.setMinHeight(0);
        key.setPadding(0, 0, 0, 0);
        key.setMaxLines(1);
        key.setHorizontallyScrolling(false);
        key.setTextColor(theme.text());
        key.setTextSize(theme.size());
        key.setAutoSizeTextTypeUniformWithConfiguration(8, theme.size(), 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        key.setTypeface(Typeface.create(Typeface.create(KeyboardPreferences.FONTS.get(theme.font()),
            Typeface.NORMAL), theme.weight(), false));
        key.setFocusable(true);
        key.setStateListAnimator(null);
    }

    private void haptic(Button key) {
        if (!prefs.values.getBoolean("haptic", true)) return;
        if (!hasVibrator) return;
        if (!hasAmplitudeControl) {
            key.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
            return;
        }
        int intensity = prefs.values.getInt("haptic_intensity", 50);
        int amplitude = Math.max(1, Math.min(255, Math.round(intensity * 255f / 100)));
        vibrator.vibrate(android.os.VibrationEffect.createOneShot(12, amplitude),
            new android.os.VibrationAttributes.Builder().setUsage(android.os.VibrationAttributes.USAGE_TOUCH).build());
    }

    private void addKey(LinearLayout row, Button key, LinearLayout.LayoutParams params) {
        setKeyBackground(key, keyBackground());
        row.addView(key, params);
    }

    private void setKeyBackground(Button key, GradientDrawable background) {
        int margin = Math.min(dp(prefs.values.getInt("key_gap", 3)) / 2, rowHeight / 8);
        var ripple = new RippleDrawable(ColorStateList.valueOf((theme.text() & 0xffffff) | 0x44000000),
            background, null);
        key.setBackground(new android.graphics.drawable.InsetDrawable(ripple, margin));
        key.setPadding(margin + dp(2), margin, margin + dp(2), margin);
    }

    private GradientDrawable keyBackground() {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(theme.key());
        drawable.setCornerRadius(dp(3));
        if (theme.outlined()) drawable.setStroke(dp(1), theme.border());
        return drawable;
    }

    private void shift(Button button) {
        shifted = !shifted;
        locked = false;
        manualShift = true;
        updateShift();
    }

    private void scheduleSentenceCase(long delay) {
        if (locked || manualShift ||
            !prefs.values.getBoolean("auto_capitalize", true) || !isInputViewShown()) return;
        // Preserve a queued boundary check when a subsequent selection event arrives.
        if (delay > 0 && echoHandler.hasCallbacks(refreshSentenceCase)) return;
        echoHandler.removeCallbacks(refreshSentenceCase);
        echoHandler.postDelayed(refreshSentenceCase, delay);
    }

    private void updateSentenceCase() {
        updateSentenceCase(false);
    }

    private void updateSentenceCase(boolean opening) {
        if (manualShift || locked) return;
        boolean capitalize = false;
        EditorInfo editor = getCurrentInputEditorInfo();
        if (editor != null && prefs.values.getBoolean("auto_capitalize", true) &&
            (editor.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT) {
            int variation = editor.inputType & InputType.TYPE_MASK_VARIATION;
            boolean prose = switch (variation) {
                case InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
                    InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
                    InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT -> true;
                default -> false;
            };
            InputConnection input = getCurrentInputConnection();
            if (prose && input != null) {
                capitalize = (opening && editor.initialSelStart == 0 && editor.initialSelEnd == 0)
                    || atStartOfLine(input)
                    || (input.getCursorCapsMode(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
                    & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0;
            }
        }
        if (shifted != capitalize) {
            shifted = capitalize;
            updateShift();
        }
    }

    private boolean atStartOfLine(InputConnection input) {
        CharSequence before = input.getTextBeforeCursor(128, 0);
        if (before == null) return false;
        for (int i = before.length() - 1; i >= 0; i--) {
            char c = before.charAt(i);
            if (c == '\n' || c == '\r') return true;
            if (c != ' ' && c != '\t') return false;
        }
        return false;
    }

    private String displayed(String letter) { return shifted ? letter.toUpperCase(layout.locale()) : letter; }

    private void updateShift() {
        for (Letter letter : letters) {
            String value = displayed(letter.value());
            if (!value.contentEquals(letter.button().getText())) letter.button().setText(value);
            if (value.contentEquals(letter.button().getContentDescription())) continue;
            SpannableString spoken = new SpannableString(value);
            spoken.setSpan(new LocaleSpan(layout.locale()), 0, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            letter.button().setContentDescription(spoken);
        }
        if (shiftKey == null) return;
        shiftKey.setText(locked ? "⇪" : shifted ? "⬆" : "⇧");
        shiftKey.setStateDescription(locked ? t("Закреплён", "Locked") : shifted ?
            t("Включён на одну букву", "On for one letter") : t("Выключен", "Off"));
    }

    private void nextLayout(Button button) {
        List<KeyboardPreferences.Layout> enabled = prefs.enabled();
        if (enabled.size() == 1) {
            notice(t("Включена одна раскладка", "One layout is enabled"));
            return;
        }
        var next = enabled.get((enabled.indexOf(layout) + 1) % enabled.size());
        stopVoice();
        prefs.values.edit().putString("current", next.code()).apply();
        redraw(button, "language");
    }

    private void showPreview(Button key) {
        dismissPreview();
        if (!key.isAttachedToWindow()) return;
        TextView enlarged = new TextView(this);
        enlarged.setGravity(Gravity.CENTER);
        enlarged.setText(key.getText());
        enlarged.setTextSize(Math.max(42, theme.size() + 12));
        enlarged.setTypeface(Typeface.create(key.getTypeface(), Math.max(750, theme.weight()), false));
        int surface = blendPreviewColors(theme.key(), theme.text(), .12f);
        int textColor = theme.text();
        if (previewContrast(surface, textColor) < 4.5) {
            surface = theme.key();
            if (previewContrast(surface, textColor) < 4.5) {
                textColor = Color.luminance(surface) > .179f ? Color.BLACK : Color.WHITE;
            }
        }
        enlarged.setTextColor(textColor);
        GradientDrawable popupBackground = keyBackground();
        popupBackground.setColor(surface);
        popupBackground.setStroke(dp(2), blendPreviewColors(surface, textColor, .7f));
        enlarged.setBackground(popupBackground);
        enlarged.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int popupWidth = Math.max(dp(76), key.getWidth());
        int popupHeight = dp(86);
        preview = new PopupWindow(enlarged, popupWidth, popupHeight, false);
        previewKey = key;
        preview.setAnimationStyle(0);
        preview.setTouchable(false);
        preview.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        preview.showAsDropDown(key, (key.getWidth() - popupWidth) / 2, -(key.getHeight() + popupHeight));
    }

    private void dismissPreview() {
        previewHandler.removeCallbacks(hidePreview);
        previewKey = null;
        if (preview == null) return;
        preview.dismiss();
        preview = null;
    }

    private static int blendPreviewColors(int base, int accent, float amount) {
        return Color.rgb(
            Math.round(Color.red(base) + (Color.red(accent) - Color.red(base)) * amount),
            Math.round(Color.green(base) + (Color.green(accent) - Color.green(base)) * amount),
            Math.round(Color.blue(base) + (Color.blue(accent) - Color.blue(base)) * amount));
    }

    private static double previewContrast(int background, int foreground) {
        float a = Color.luminance(background);
        float b = Color.luminance(foreground);
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05);
    }

    private void commit(String value) {
        InputConnection input = getCurrentInputConnection();
        if (input != null && input.commitText(value, 1)) scheduleSentenceCase(0);
    }

    private boolean commitKey(Button key, String value) {
        InputConnection input = getCurrentInputConnection();
        if (input == null || !input.commitText(value, 1)) return false;
        if (" .!?…".contains(value)) scheduleSentenceCase(0);
        if (canEchoTypedStatus()) {
            if (pendingEcho.length() == 0) echoHandler.postDelayed(publishEcho, 45);
            else pendingEcho.append(", ");
            pendingEcho.append(key.getContentDescription());
        }
        return true;
    }

    private boolean canEchoTypedStatus() {
        return typedStatus != null && isInputViewShown() && !privateField() &&
            accessibility.isTouchExplorationEnabled() && prefs.values.getBoolean("explicit_talkback_echo", true);
    }

    private void publishTypedStatus() {
        if (canEchoTypedStatus() && pendingEcho.length() > 0) {
            typedStatus.setText(android.text.SpannedString.valueOf(pendingEcho));
        }
        pendingEcho.clear();
    }

    private void clearTypedStatus() {
        echoHandler.removeCallbacks(publishEcho);
        pendingEcho.clear();
        if (typedStatus != null) typedStatus.setText(null);
    }

    private void editorAction(int action) {
        InputConnection input = getCurrentInputConnection();
        if (input == null || !input.performContextMenuAction(action)) {
            notice(t("Поле не поддерживает это действие", "This field does not support that action"));
        }
    }

    private void backspaceKey(LinearLayout row, float weight) {
        Button key = action(row, "⌫", t("Стереть", "Backspace"), "delete", weight, button -> backspace());
        Runnable repeat = new Runnable() {
            @Override public void run() {
                if (!key.isPressed() || !key.isAttachedToWindow() || !isInputViewShown()) return;
                backspace();
                key.postDelayed(this, 55);
            }
        };
        key.setOnLongClickListener(view -> {
            key.removeCallbacks(repeat);
            backspace();
            if (key.isPressed()) key.postDelayed(repeat, 55);
            return true;
        });
    }

    private void backspace() {
        InputConnection input = getCurrentInputConnection();
        if (input == null) return;
        CharSequence selected = input.getSelectedText(0);
        if (selected != null && selected.length() > 0) {
            input.commitText("", 1);
            return;
        }
        CharSequence before = input.getTextBeforeCursor(128, 0);
        if (before == null) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        } else if (before.length() > 0) {
            BreakIterator iterator = BreakIterator.getCharacterInstance();
            iterator.setText(before.toString());
            int previous = iterator.preceding(before.length());
            if (previous >= 0) input.deleteSurroundingText(before.length() - previous, 0);
        }
    }

    private String enterLabel() {
        EditorInfo editor = getCurrentInputEditorInfo();
        if (editor == null || (editor.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return t("Ввод", "Enter");
        if (editor.actionLabel != null) return editor.actionLabel.toString();
        return switch (editor.imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_DONE -> t("Готово", "Done");
            case EditorInfo.IME_ACTION_GO -> t("Перейти", "Go");
            case EditorInfo.IME_ACTION_NEXT -> t("Далее", "Next");
            case EditorInfo.IME_ACTION_PREVIOUS -> t("Назад", "Previous");
            case EditorInfo.IME_ACTION_SEARCH -> t("Поиск", "Search");
            case EditorInfo.IME_ACTION_SEND -> t("Отправить", "Send");
            default -> t("Ввод", "Enter");
        };
    }

    private void enter() {
        EditorInfo editor = getCurrentInputEditorInfo();
        InputConnection input = getCurrentInputConnection();
        if (input == null) return;
        if (editor != null && (editor.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
            editor.actionLabel != null && input.performEditorAction(editor.actionId)) return;
        if (!sendDefaultEditorAction(true)) {
            if (editor != null && editor.inputType == InputType.TYPE_NULL) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
            else commit("\n");
        }
    }

    private boolean privateField() {
        EditorInfo editor = getCurrentInputEditorInfo();
        if (editor == null || editor.inputType == InputType.TYPE_NULL) return true;
        int type = editor.inputType & (InputType.TYPE_MASK_CLASS | InputType.TYPE_MASK_VARIATION);
        return type == (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD) ||
            type == (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) ||
            type == (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
            type == (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }

    private void toggleVoice() {
        if (recognizer != null) {
            stopVoice();
            return;
        }
        if (privateField()) {
            notice(t("Голосовой ввод недоступен в этом поле", "Voice input is unavailable in this field"));
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            notice(t("После разрешения нажмите микрофон снова", "After granting permission, tap the microphone again"));
            startActivity(new Intent(this, MicrophoneActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        String service = prefs.values.getString("voice", "");
        try {
            if (service.equals("local") && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            } else if (service.isEmpty() && SpeechRecognizer.isRecognitionAvailable(this)) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            } else {
                ComponentName selected = ComponentName.unflattenFromString(service);
                boolean available = selected != null && SettingsActivity.recognitionServices(this).stream()
                    .anyMatch(info -> selected.equals(new ComponentName(info.serviceInfo.packageName, info.serviceInfo.name)));
                if (!available) {
                    notice(t("Сервис распознавания недоступен", "Recognition service unavailable"));
                    return;
                }
                recognizer = SpeechRecognizer.createSpeechRecognizer(this, selected);
            }
            SpeechRecognizer session = recognizer;
            session.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle params) {}
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() {}
                @Override public void onPartialResults(Bundle results) {}
                @Override public void onEvent(int type, Bundle params) {}
                @Override public void onError(int error) {
                    if (recognizer != session) return;
                    stopVoice();
                    notice(t("Не удалось распознать речь", "Speech recognition failed"));
                }
                @Override public void onResults(Bundle results) {
                    if (recognizer != session) return;
                    ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty() && !privateField()) commit(matches.get(0));
                    stopVoice();
                }
            });
            Intent request = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, layout.locale().toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            session.startListening(request);
            updateVoiceKey();
        } catch (RuntimeException error) {
            stopVoice();
            notice(t("Не удалось открыть сервис распознавания", "Could not start recognition service"));
        }
    }

    private void stopVoice() {
        SpeechRecognizer session = recognizer;
        recognizer = null;
        if (session != null) session.destroy();
        updateVoiceKey();
    }

    private void updateVoiceKey() {
        if (voiceKey == null) return;
        setToolbarIcon(voiceKey, recognizer == null ? R.drawable.ic_microphone : R.drawable.ic_stop);
        voiceKey.setContentDescription(recognizer == null ? t("Голосовой ввод", "Voice input") :
            t("Отменить голосовой ввод", "Cancel voice input"));
        voiceKey.setStateDescription(recognizer == null ? null : t("Идёт распознавание", "Listening"));
    }

    private String t(String ru, String en) { return prefs.label(ru, en); }
    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private void notice(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
