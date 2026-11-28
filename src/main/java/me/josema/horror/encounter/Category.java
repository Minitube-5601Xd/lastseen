package me.josema.horror.encounter;

/** Familia de un encuentro. Determina la sección de config.yml donde vive. */
public enum Category {
    ANOMALY("anomalies"),
    ENTITY("entities"),
    STRUCTURE("structures");

    private final String section;

    Category(String section) { this.section = section; }

    public String section() { return section; }
}
