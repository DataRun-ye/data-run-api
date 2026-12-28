package org.nmcpye.datarun.common.enumeration;

public enum ValueTypeRendering {
    DEFAULT,
    DROPDOWN,
    VERTICAL_RADIOBUTTONS,
    HORIZONTAL_RADIOBUTTONS,
    VERTICAL_CHECKBOXES,
    HORIZONTAL_CHECKBOXES,
    SHARED_HEADER_RADIOBUTTONS,
    ICONS_AS_BUTTONS,
    SPINNER,
    ICON,
    TOGGLE,
    VALUE,
    SLIDER,
    LINEAR_SCALE,
    AUTOCOMPLETE,
    QR_CODE,
    /**
     * Nothing sets it. Three published versions store it on their scanned-code field (production, 2026-12-28), and
     * the stored versions are read with Hibernate's default JSON mapper, which refuses an unknown constant, so it
     * stays.
     */
    BAR_CODE,
    /** Nothing sets it; no published version stores it (production, 2026-12-28). */
    GS1_DATAMATRIX
}
