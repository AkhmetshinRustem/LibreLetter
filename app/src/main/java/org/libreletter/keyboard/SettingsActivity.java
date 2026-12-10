// SPDX-License-Identifier: GPL-3.0-only
package org.libreletter.keyboard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntConsumer;

public final class SettingsActivity extends Activity {
    private KeyboardPreferences prefs;
    private LinearLayout content;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new KeyboardPreferences(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(true);
        scroll.setPadding(dp(16), dp(12), dp(16), dp(12));
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(dp(16) + bars.left, dp(12) + bars.top,
                dp(16) + bars.right, dp(12) + bars.bottom);
            return insets;
        });
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        setContentView(scroll);

        heading("LibreLetter");
        button(t("1. Включить LibreLetter в системе", "1. Enable LibreLetter in system settings"),
            () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button(t("2. Выбрать LibreLetter по умолчанию", "2. Choose LibreLetter as default"),
            () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        EditText sample = new EditText(this);
        sample.setHint(t("Поле для проверки клавиатуры", "Try the keyboard here"));
        sample.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        content.addView(sample);
        sample.clearFocus();
        content.setFocusableInTouchMode(true);
        content.requestFocus();

        button(t("Языки клавиатуры", "Keyboard languages"), this::chooseLanguages);

        heading(t("Оформление", "Appearance"));
        button(t("Выбрать тему", "Choose theme"), this::chooseTheme);
        Switch contrast = preferenceSwitch("high_contrast", t("Высокий контраст", "High contrast"), false);
        button(t("Контрастные темы", "High contrast themes"), () -> chooseContrastTheme(contrast));
        button(t("Сохранить свою тему", "Save custom theme"), this::saveTheme);
        button(t("Удалить сохранённую тему", "Delete saved theme"), this::deleteTheme);
        themeColor(0, t("Цвет основного фона", "Keyboard background color"));
        themeColor(1, t("Цвет фона клавиш", "Key background color"));
        themeColor(2, t("Цвет текста клавиш", "Key text color"));
        themeColor(3, t("Цвет рамки клавиш", "Key border color"));
        button(t("Цвет клавиши Enter", "Enter key color"), () ->
            palette(t("Цвет клавиши Enter", "Enter key color"), prefs.values.getInt("enter_color", 0xff315a8c),
                value -> prefs.values.edit().putInt("enter_color", value).apply()));
        button(t("Рамка клавиш", "Key border"), () -> {
            String[] options = {t("Выключена", "Off"), t("Включена", "On")};
            pick(t("Рамка клавиш", "Key border"), options, prefs.regularTheme().outlined() ? 1 : 0,
                index -> updateTheme(4, index));
        });
        button(t("Толщина текста", "Font weight"), () ->
            number(t("Толщина текста", "Font weight"), prefs.regularTheme().weight(), 100, 900,
                value -> updateTheme(5, value)));
        button(t("Размер текста", "Font size"),
            () -> number(t("Размер текста (sp)", "Font size (sp)"), prefs.regularTheme().size(), 8, 64,
                value -> updateTheme(6, value)));
        button(t("Шрифт клавиш", "Key font"), () -> {
            String[] fonts = {t("Без засечек", "Sans serif"), t("С засечками", "Serif"),
                t("Моноширинный", "Monospace"), t("Узкий", "Condensed")};
            pick(t("Шрифт клавиш", "Key font"), fonts, prefs.regularTheme().font(), index -> updateTheme(7, index));
        });
        preferenceSwitch("preview", t("Увеличивать нажатую клавишу", "Show key preview"), true);

        button(t("Смещение рядов по раскладкам", "Row offsets by layout"), this::chooseRowLayout);
        button(t("Расстояние между клавишами", "Space between keys"), () ->
            numberSetting("key_gap", t("Расстояние между клавишами (dp)", "Space between keys (dp)"), 3, 0, 20));
        button(t("Масштаб клавиатуры", "Keyboard scale"), () ->
            numberSetting("scale", t("Масштаб клавиатуры (%)", "Keyboard scale (%)"), 100, 55, 175));
        button(t("Высота клавиатуры", "Keyboard height"), () ->
            numberSetting("height", t("Высота клавиатуры (dp)", "Keyboard height (dp)"), 310, 150, 650));

        heading(t("Ввод", "Input"));
        preferenceSwitch("haptic", t("Виброотклик клавиш", "Key vibration"), true);
        button(t("Сила виброотклика", "Vibration intensity"), () -> {
            android.os.Vibrator vibrator = getSystemService(android.os.VibratorManager.class).getDefaultVibrator();
            if (!vibrator.hasVibrator()) {
                notice(t("Вибрация недоступна на этом устройстве", "Vibration is unavailable on this device"));
            } else if (!vibrator.hasAmplitudeControl()) {
                notice(t("Устройство не поддерживает изменение силы вибрации", "This device cannot adjust vibration intensity"));
            } else {
                numberSetting("haptic_intensity", t("Сила виброотклика (%)", "Vibration intensity (%)"), 50, 1, 100);
            }
        });
        preferenceSwitch("caps_lock", t("Разрешить фиксацию Shift", "Allow Caps Lock"), true);
        preferenceSwitch("auto_capitalize", t("Заглавная буква в начале предложения", "Capitalize sentences"), true);
        button(t("Сервис голосового ввода", "Voice input service"), this::chooseVoice);

        heading(t("Скринридер", "Screen reader"));
        preferenceSwitch("explicit_talkback_echo",
            t("Подтверждать введённые символы через TalkBack", "Confirm typed characters with TalkBack"), true);
        button(t("Озвучивание набора TalkBack", "TalkBack typing echo"), this::showTalkBackEchoHelp);
        button(t("Способ ввода", "Typing method"), () -> {
            String[] modes = {t("Двойное касание", "Double tap"), t("Отрыв пальца", "Lift to type")};
            pick(t("Способ ввода со скринридером", "Screen reader typing method"), modes,
                prefs.values.getBoolean("lift_to_type", false) ? 1 : 0,
                index -> prefs.values.edit().putBoolean("lift_to_type", index == 1).apply());
        });

        heading(t("О приложении", "About"));
        TextView about = new TextView(this);
        String version;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException error) {
            version = "";
        }
        about.setText(getString(R.string.about_description, version));
        about.setTextSize(16);
        about.setPadding(0, dp(8), 0, dp(8));
        content.addView(about);
        button(t("Полный текст лицензии GPLv3", "Full GPLv3 license text"), this::showLicense);
        button("AkhmetshinRustem · GitHub", this::openAuthorRepositories);
        TextView copyright = new TextView(this);
        copyright.setText(R.string.author_copyright);
        copyright.setTextSize(16);
        copyright.setPadding(0, dp(8), 0, dp(8));
        content.addView(copyright);
    }

    private void openAuthorRepositories() {
        Intent intent = new Intent(Intent.ACTION_VIEW,
            Uri.parse("https://github.com/AkhmetshinRustem?tab=repositories"));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            notice(t("Не удалось открыть страницу GitHub", "Could not open the GitHub page"));
        }
    }

    private void showTalkBackEchoHelp() {
        new AlertDialog.Builder(this).setTitle(t("Озвучивание набора TalkBack", "TalkBack typing echo"))
            .setMessage(t(
                "В настройках TalkBack найдите «Озвучивать нажимаемые клавиши» для экранной клавиатуры и выберите озвучивание символов. Название и расположение пункта зависят от версии TalkBack.",
                "In TalkBack settings, find Keyboard echo for the on-screen keyboard and choose character echo. The menu may vary by TalkBack version."))
            .setNeutralButton(t("Специальные возможности", "Accessibility settings"),
                (dialog, which) -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            .setPositiveButton(android.R.string.ok, null).show();
    }

    private void showLicense() {
        try (java.io.InputStream input = getAssets().open("LICENSE")) {
            String license = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            new AlertDialog.Builder(this).setTitle("GNU GPLv3")
                .setMessage(license).setPositiveButton(android.R.string.ok, null).show();
        } catch (java.io.IOException error) {
            notice(t("Не удалось открыть лицензию", "Could not open the license"));
        }
    }

    static List<ResolveInfo> recognitionServices(Context context) {
        return context.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
    }

    private void chooseVoice() {
        List<String> names = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        names.add(t("Системный сервис", "System default"));
        ids.add("");
        if (SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            names.add(t("Распознавание на устройстве", "On-device recognition"));
            ids.add("local");
        }
        for (ResolveInfo service : recognitionServices(this)) {
            names.add(service.loadLabel(getPackageManager()) + " (" + service.serviceInfo.packageName + ")");
            ids.add(new ComponentName(service.serviceInfo.packageName, service.serviceInfo.name).flattenToString());
        }
        pick(t("Сервис голосового ввода", "Voice input service"), names.toArray(String[]::new),
            ids.indexOf(prefs.values.getString("voice", "")),
            index -> prefs.values.edit().putString("voice", ids.get(index)).apply());
    }

    private String[] customNames() {
        String[] names = prefs.themes.getAll().keySet().toArray(String[]::new);
        Arrays.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private void chooseLanguages() {
        LinearLayout list = dialogControls();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        for (var layout : KeyboardPreferences.LAYOUTS) {
            Switch toggle = new Switch(this);
            toggle.setText(layout.name());
            toggle.setTextLocale(layout.locale());
            toggle.setMinHeight(dp(48));
            toggle.setChecked(prefs.enabled().contains(layout));
            list.addView(toggle);
            toggle.setOnCheckedChangeListener((control, enabled) -> {
                var codes = new HashSet<String>();
                for (var active : prefs.enabled()) codes.add(active.code());
                if (enabled) codes.add(layout.code());
                else codes.remove(layout.code());
                if (codes.isEmpty()) {
                    toggle.setChecked(true);
                    notice(t("Оставьте хотя бы одну раскладку", "Keep at least one layout enabled"));
                } else {
                    prefs.values.edit().putStringSet("layouts", codes).apply();
                }
            });
        }

        new AlertDialog.Builder(this).setTitle(t("Языки клавиатуры", "Keyboard languages")).setView(scroll)
            .setPositiveButton(android.R.string.ok, null).show();
    }

    private void chooseTheme() {
        String[] saved = customNames();
        var presets = KeyboardPreferences.STANDARD_THEMES;
        String[] names = new String[saved.length + presets.size()];
        for (int i = 0; i < presets.size(); i++) {
            var preset = presets.get(i);
            names[i] = t(preset.russian(), preset.english());
        }
        System.arraycopy(saved, 0, names, presets.size(), saved.length);
        new AlertDialog.Builder(this).setTitle(t("Выбрать тему", "Choose theme")).setItems(names,
            (dialog, index) -> prefs.theme(index < presets.size() ? presets.get(index).theme() :
                KeyboardPreferences.Theme.decode(prefs.themes.getString(saved[index - presets.size()], null)))).show();
    }

    private void chooseContrastTheme(Switch contrast) {
        String[] names = KeyboardPreferences.CONTRAST_THEMES.stream()
            .map(preset -> t(preset.russian(), preset.english())).toArray(String[]::new);
        pick(t("Контрастные темы", "High contrast themes"), names, prefs.contrastIndex(), index -> {
            prefs.values.edit().putInt("contrast_theme", index).putBoolean("high_contrast", true).apply();
            contrast.setChecked(true);
        });
    }

    private void saveTheme() {
        edit(t("Название темы", "Theme name"), "", InputType.TYPE_CLASS_TEXT, value -> {
            if (value.isEmpty()) throw new IllegalArgumentException();
            Runnable save = () -> prefs.themes.edit().putString(value, prefs.regularTheme().encode()).apply();
            if (prefs.themes.contains(value)) {
                new AlertDialog.Builder(this).setTitle(t("Заменить тему?", "Replace theme?"))
                    .setMessage(value).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> save.run()).show();
            } else save.run();
        });
    }

    private void deleteTheme() {
        String[] saved = customNames();
        if (saved.length == 0) {
            notice(t("Нет сохранённых тем", "No saved themes"));
            return;
        }
        new AlertDialog.Builder(this).setTitle(t("Удалить сохранённую тему", "Delete saved theme"))
            .setItems(saved, (dialog, index) -> new AlertDialog.Builder(this)
                .setTitle(t("Удалить тему?", "Delete theme?")).setMessage(saved[index])
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (confirm, which) ->
                    prefs.themes.edit().remove(saved[index]).apply()).show()).show();
    }

    private void themeColor(int field, String title) {
        button(title, () -> {
            var theme = prefs.regularTheme();
            int[] colors = {theme.background(), theme.key(), theme.text(), theme.border()};
            palette(title, colors[field], value -> updateTheme(field, value));
        });
    }

    private void palette(String title, int current, IntConsumer apply) {
        LinearLayout controls = dialogControls();
        TextView swatch = new TextView(this);
        swatch.setGravity(android.view.Gravity.CENTER);
        swatch.setMinHeight(dp(48));
        controls.addView(swatch);
        int[] channels = {Color.red(current), Color.green(current), Color.blue(current)};
        Runnable preview = () -> {
            int color = Color.rgb(channels[0], channels[1], channels[2]);
            swatch.setBackgroundColor(color);
            swatch.setTextColor(Color.luminance(color) > 0.179 ? Color.BLACK : Color.WHITE);
            swatch.setText(String.format(java.util.Locale.ROOT, "#%06X", color & 0xffffff));
        };
        preview.run();
        String[] names = {t("Красный", "Red"), t("Зелёный", "Green"), t("Синий", "Blue")};
        for (int i = 0; i < names.length; i++) {
            int channel = i;
            slider(controls, names[i], channels[i], 0, 255, value -> {
                channels[channel] = value;
                preview.run();
            });
        }
        new AlertDialog.Builder(this).setTitle(title).setView(controls)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, (dialog, which) ->
                apply.accept(Color.rgb(channels[0], channels[1], channels[2]))).show();
    }

    private void updateTheme(int field, int value) {
        var theme = prefs.regularTheme();
        int[] fields = {theme.background(), theme.key(), theme.text(), theme.border(),
            theme.outlined() ? 1 : 0, theme.weight(), theme.size(), theme.font()};
        fields[field] = value;
        prefs.theme(new KeyboardPreferences.Theme(fields[0], fields[1], fields[2], fields[3],
            fields[4] != 0, fields[5], fields[6], fields[7]));
    }

    private void chooseRowLayout() {
        String[] names = KeyboardPreferences.LAYOUTS.stream().map(KeyboardPreferences.Layout::name).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle(t("Выберите раскладку", "Choose layout"))
            .setItems(names, (dialog, index) -> chooseRow(KeyboardPreferences.LAYOUTS.get(index))).show();
    }

    private void chooseRow(KeyboardPreferences.Layout layout) {
        String[] rows = {t("Верхний ряд", "Top row"), t("Средний ряд", "Middle row"), t("Нижний ряд", "Bottom row")};
        new AlertDialog.Builder(this).setTitle(layout.name()).setItems(rows, (dialog, index) -> {
            int row = index + 1;
            int fallback = 0;
            String key = "row_offset_" + layout.code() + "_" + row;
            number(layout.name() + " · " + rows[index] + " (dp)", prefs.rowOffset(layout.code(), row, fallback), 0, 80,
                value -> prefs.values.edit().putInt(key, value).apply());
        }).show();
    }
    private void numberSetting(String key, String title, int fallback, int minimum, int maximum) {
        number(title, prefs.values.getInt(key, fallback), minimum, maximum,
            value -> prefs.values.edit().putInt(key, value).apply());
    }

    private void number(String title, int current, int minimum, int maximum, IntConsumer apply) {
        LinearLayout controls = dialogControls();
        android.widget.SeekBar slider = slider(controls, title, current, minimum, maximum, value -> {});
        new AlertDialog.Builder(this).setTitle(title).setView(controls)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, (dialog, which) -> apply.accept(slider.getProgress())).show();
    }

    private LinearLayout dialogControls() {
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(24), dp(12), dp(24), dp(12));
        return controls;
    }

    private android.widget.SeekBar slider(LinearLayout controls, String name, int current, int minimum, int maximum,
                                         IntConsumer changed) {
        TextView valueLabel = new TextView(this);
        android.widget.SeekBar slider = new android.widget.SeekBar(this);
        slider.setMin(minimum);
        slider.setMax(maximum);
        slider.setProgress(current);
        slider.setMinHeight(dp(48));
        slider.setContentDescription(name);
        valueLabel.setText(String.format(java.util.Locale.getDefault(), "%s · %d", name, slider.getProgress()));
        controls.addView(valueLabel);
        controls.addView(slider);
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar bar, int value, boolean fromUser) {
                valueLabel.setText(String.format(java.util.Locale.getDefault(), "%s · %d", name, value));
                changed.accept(value);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar bar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar bar) {}
        });
        return slider;
    }

    private void edit(String title, String value, int inputType, java.util.function.Consumer<String> apply) {
        EditText field = new EditText(this);
        field.setContentDescription(title);
        field.setSingleLine(true);
        field.setInputType(inputType);
        field.setText(value);
        field.setSelectAllOnFocus(true);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(field)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                apply.accept(field.getText().toString().trim());
                dialog.dismiss();
            } catch (IllegalArgumentException error) {
                field.setError(t("Проверьте значение", "Check the value"));
            }
        }));
        dialog.show();
    }

    private void pick(String title, String[] options, int selected, IntConsumer apply) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(options, selected, (dialog, index) -> {
            apply.accept(index);
            dialog.dismiss();
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private Switch preferenceSwitch(String key, String title, boolean fallback) {
        Switch toggle = new Switch(this);
        toggle.setText(title);
        toggle.setMinHeight(dp(48));
        toggle.setChecked(prefs.values.getBoolean(key, fallback));
        toggle.setOnCheckedChangeListener((view, checked) -> prefs.values.edit().putBoolean(key, checked).apply());
        content.addView(toggle);
        return toggle;
    }

    private void heading(String title) {
        TextView heading = new TextView(this);
        heading.setText(title);
        heading.setTextSize(22);
        heading.setPadding(0, dp(16), 0, dp(8));
        heading.setAccessibilityHeading(true);
        content.addView(heading);
    }

    private void button(String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        content.addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private String t(String ru, String en) { return prefs.label(ru, en); }
    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }
    private void notice(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
