// SPDX-License-Identifier: GPL-3.0-only
package org.libreletter.keyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.content.res.Resources;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

final class KeyboardPreferences {
    record Layout(String code, String name, String first, String second, String third) {
        Locale locale() { return Locale.forLanguageTag(code); }
    }

    static final List<Layout> LAYOUTS = List.of(
        new Layout("en", "English", "qwertyuiop", "asdfghjkl", "zxcvbnm"),
        new Layout("ru", "Русский", "йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"),
        new Layout("uk", "Українська", "йцукенгшщзхї", "фівапролджє", "ячсмитьбюґ"),
        new Layout("de", "Deutsch", "qwertzuiopü", "asdfghjklöä", "yxcvbnmß"),
        new Layout("fr", "Français", "azertyuiop", "qsdfghjklm", "wxcvbnàéèçù"),
        new Layout("es", "Español", "qwertyuiop", "asdfghjklñ", "zxcvbnmáéíóú"),
        new Layout("it", "Italiano", "qwertyuiopè", "asdfghjklòà", "zxcvbnmìùé"),
        new Layout("pt", "Português", "qwertyuiop", "asdfghjklç", "zxcvbnmáãéõ"),
        new Layout("tr", "Türkçe", "qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"),
        new Layout("be", "Беларуская", "йцукенгшўзх", "фывапролджэ", "ячсмітьбюё"),
        new Layout("bg", "Български", "явертъуиопшщ", "асдфгхйкл", "зьцжбнмчю"),
        new Layout("sr", "Српски", "љњертзуиопшђ", "асдфгхјклчћ", "џцвбнмж"),
        new Layout("el", "Ελληνικά", "ςερτυθιοπ", "ασδφγηξκλ", "ζχψωβνμ"),
        new Layout("pl", "Polski", "qwertyuiopó", "asdfghjkląęł", "zxcvbnmżźćńś"),
        new Layout("cs", "Čeština", "qwertzuiopúůó", "asdfghjklýíéšť", "yxcvbnmáčďěňřž"),
        new Layout("ro", "Română", "qwertyuiopăî", "asdfghjklșț", "zxcvbnmâ"),
        new Layout("sv", "Svenska", "qwertyuiopå", "asdfghjklöä", "zxcvbnm"),
        new Layout("fi", "Suomi", "qwertyuiopå", "asdfghjklöä", "zxcvbnm"),
        new Layout("da", "Dansk", "qwertyuiopå", "asdfghjklæø", "zxcvbnm"),
        new Layout("nb", "Norsk bokmål", "qwertyuiopå", "asdfghjkløæ", "zxcvbnm"),
        new Layout("nl", "Nederlands", "qwertyuiop", "asdfghjkl", "zxcvbnméëï")
    );

    static final List<String> FONTS = List.of("sans-serif", "serif", "monospace", "sans-serif-condensed");
    static final Theme DARK = new Theme(Color.BLACK, 0xff303030, Color.WHITE, 0xff777777, false, 600, 22, 0);
    static final Theme LIGHT = new Theme(0xfff4f6fa, 0xff8290a2, 0xff090f1a, 0xff52637b, true, 600, 22, 0);
    static final Theme CONTRAST = new Theme(Color.BLACK, 0xff595959, 0xffffff00, Color.WHITE, true, 700, 22, 0);
    record Preset(String russian, String english, Theme theme) {}

    static final List<Preset> STANDARD_THEMES = List.of(
        new Preset("Графит", "Graphite", DARK),
        new Preset("Светлая", "Light", LIGHT),
        new Preset("Полночь", "Midnight", new Theme(0xff0e1628, 0xff344864, 0xfff2f7ff, 0xff879fbe, false, 600, 22, 0)),
        new Preset("Лес", "Forest", new Theme(0xff101d18, 0xff365749, 0xfff0fff5, 0xff86aa96, false, 600, 22, 0)),
        new Preset("Слива", "Plum", new Theme(0xff211622, 0xff5b3a55, 0xfffff0f9, 0xffb58cae, false, 600, 22, 0)),
        new Preset("Бумага", "Paper", new Theme(0xfff6f1e6, 0xffddcfb5, 0xff252018, 0xff77694f, true, 600, 22, 0))
    );

    static final List<Preset> CONTRAST_THEMES = List.of(
        new Preset("Жёлтый на чёрном", "Yellow on black", CONTRAST),
        new Preset("Белый на чёрном", "White on black", new Theme(Color.BLACK, 0xff303030, Color.WHITE, Color.WHITE, true, 700, 22, 0)),
        new Preset("Чёрный на белом", "Black on white", new Theme(Color.WHITE, 0xffeeeeee, Color.BLACK, Color.BLACK, true, 700, 22, 0)),
        new Preset("Голубой на чёрном", "Cyan on black", new Theme(Color.BLACK, 0xff252525, 0xff83f4ff, 0xff83f4ff, true, 700, 22, 0))
    );

    record Theme(int background, int key, int text, int border, boolean outlined, int weight, int size, int font) {
        String encode() {
            try {
                return new JSONObject().put("background", background).put("key", key)
                    .put("text", text).put("border", border).put("outlined", outlined)
                    .put("weight", weight).put("size", size).put("font", font).toString();
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        }

        static Theme decode(String serialized) {
            if (serialized == null) return DARK;
            try {
                JSONObject json = new JSONObject(serialized);
                return new Theme(json.getInt("background"), json.getInt("key"), json.getInt("text"),
                    json.getInt("border"), json.getBoolean("outlined"), json.getInt("weight"),
                    json.getInt("size"), json.getInt("font"));
            } catch (JSONException error) {
                return DARK;
            }
        }
    }

    final SharedPreferences values;
    final SharedPreferences themes;

    KeyboardPreferences(Context context) {
        values = context.getSharedPreferences("keyboard", Context.MODE_PRIVATE);
        themes = context.getSharedPreferences("themes", Context.MODE_PRIVATE);
        Theme previousDefault = new Theme(0xff101318, 0xff626e80, Color.WHITE,
            0xffa1aec4, false, 600, 18, 0);
        Theme oldDark = new Theme(0xff101318, 0xff292e38, 0xfff4f5f7, 0xff596477, false, 600, 18, 0);
        if (values.contains("theme") && (Theme.decode(values.getString("theme", null)).equals(previousDefault) || Theme.decode(values.getString("theme", null)).equals(oldDark))) {
            values.edit().putString("theme", DARK.encode()).apply();
        }
        if (!values.contains("high_contrast") && regularTheme().equals(CONTRAST)) {
            values.edit().putBoolean("high_contrast", true).remove("theme").apply();
        }
        if (!values.contains("layouts")) {
            String local = Resources.getSystem().getConfiguration().getLocales().get(0).getLanguage();
            Set<String> enabled = new HashSet<>(Set.of("en"));
            for (Layout layout : LAYOUTS) {
                if (layout.code().equals(local)) enabled.add(local);
            }
            values.edit().putStringSet("layouts", enabled)
                .putString("current", enabled.contains(local) ? local : "en").apply();
        }
    }

    List<Layout> enabled() {
        Set<String> enabled = values.getStringSet("layouts", Set.of("en"));
        List<Layout> result = new ArrayList<>();
        for (Layout layout : LAYOUTS) {
            if (enabled.contains(layout.code())) result.add(layout);
        }
        return result.isEmpty() ? List.of(LAYOUTS.get(0)) : result;
    }

    int rowOffset(String code, int row, int fallback) {
        return values.getInt("row_offset_" + code + "_" + row, values.getInt("row_offset_" + row, fallback));
    }

    boolean highContrast() { return values.getBoolean("high_contrast", false); }
    int contrastIndex() { return values.getInt("contrast_theme", 0); }
    Theme regularTheme() { return Theme.decode(values.getString("theme", null)); }

    Theme theme() {
        Theme regular = regularTheme();
        if (!highContrast()) return regular;
        Theme contrast = CONTRAST_THEMES.get(contrastIndex()).theme();
        return new Theme(contrast.background(), contrast.key(), contrast.text(), contrast.border(),
            true, Math.max(600, regular.weight()), regular.size(), regular.font());
    }
    void theme(Theme theme) { values.edit().putString("theme", theme.encode()).apply(); }
    boolean ru() { return Locale.getDefault().getLanguage().equals("ru"); }
    String label(String russian, String english) { return ru() ? russian : english; }
}
