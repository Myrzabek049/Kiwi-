package com.kiwi.app;

/**
 * Seasons of the app. Each season decides what falls on the screen and what piles up.
 * Only winter is implemented for now; the others are shown as "coming soon" in the UI.
 * To add one: implement its particles in the engine and flip {@code ready} to true.
 */
public enum Season {
    WINTER("Зима", "Снег падает поверх всех приложений и копится сугробами.", 0xFF7FB8FF, true),
    SPRING("Весна", "Лепестки сакуры кружатся над экраном, на иконках растут трава и цветы, прилетают птички.", 0xFFFFA8C8, true),
    SUMMER("Лето", "Светлячки, тополиный пух и солнечные блики.", 0xFFFFD45C, false),
    AUTUMN("Осень", "Кружащиеся листья и ворох листвы внизу экрана.", 0xFFFF9A4D, false);

    public final String title;
    public final String description;
    public final int accent;
    public final boolean ready;

    Season(String title, String description, int accent, boolean ready) {
        this.title = title;
        this.description = description;
        this.accent = accent;
        this.ready = ready;
    }

    public static Season current(android.content.SharedPreferences p) {
        try {
            Season s = valueOf(p.getString(Prefs.SEASON, WINTER.name()));
            return s.ready ? s : WINTER;
        } catch (IllegalArgumentException e) {
            return WINTER;
        }
    }
}
