package com.taxonomy.exchange;

/** Native relationship direction shared by the workbench profile and generic XML exchange. */
public final class ArchiMateEndpointOrder {
    public static final String PROFILE_V3 = "taxonomy-archimate-3.1-v3";
    public static final String PROFILE_V4 = "taxonomy-archimate-3.1-v4";
    /** Explicit per-relationship projection; unrelated imported relationships keep their original endpoint convention. */
    public static final String RELATION_PROFILE = "taxonomy:endpointProfile";

    private ArchiMateEndpointOrder() { }

    public static boolean usesNativeDirections(String profileVersion) {
        return PROFILE_V3.equals(profileVersion) || PROFILE_V4.equals(profileVersion);
    }

    public static boolean reversed(String profileVersion, String taxonomyType, String nativeType) {
        if (!usesNativeDirections(profileVersion)) return false;
        return ("USES".equals(taxonomyType) || "DEPENDS_ON".equals(taxonomyType)) && "Serving".equals(nativeType)
                || "PART_OF".equals(taxonomyType) && "Composition".equals(nativeType)
                // Canonical REALIZES means the capability is realized by the service.
                // v2/v3 retain their historical order; an Association fallback never reverses.
                || PROFILE_V4.equals(profileVersion) && "REALIZES".equals(taxonomyType) && "Realization".equals(nativeType);
    }
}
