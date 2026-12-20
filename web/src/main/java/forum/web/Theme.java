package forum.web;

/** The colors of the pages. */
enum Theme {
    AUTOMATIC("", "automático"),
    LIGHT("claro", "claro"),
    DARK("escuro", "escuro");

    static final String COOKIE = "tema";

    private final String value;
    private final String label;

    Theme(String value, String label) {
        this.value = value;
        this.label = label;
    }

    /** Anything unknown means automatic, as a cookie can hold anything. */
    static Theme of(String value) {
        for (Theme theme : values()) {
            if (theme.value.equals(value)) {
                return theme;
            }
        }
        return AUTOMATIC;
    }

    public String value() {
        return value;
    }

    public String label() {
        return label;
    }

    /** The one that the button changes to. */
    public Theme next() {
        return values()[(ordinal() + 1) % values().length];
    }
}
