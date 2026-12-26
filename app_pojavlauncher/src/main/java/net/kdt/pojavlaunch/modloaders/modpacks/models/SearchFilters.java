package net.kdt.pojavlaunch.modloaders.modpacks.models;

import org.jetbrains.annotations.Nullable;

/**
 * Search filters, passed to APIs
 */
public class SearchFilters {
    public static final String TYPE_MOD = "mod";
    public static final String TYPE_MODPACK = "modpack";
    public static final String TYPE_RESOURCEPACK = "resourcepack";
    public static final String TYPE_SHADER = "shader";

    public boolean isModpack;
    /** mod | modpack | resourcepack | shader. Takes precedence over isModpack. */
    public String projectType = TYPE_MOD;
    public String name;
    @Nullable public String mcVersion;
    @Nullable public String modloader; // fabric, forge, quilt, neoforge (null = any)
    /** One of Constants.SOURCE_*; Constants.SOURCE_ANY (the default) searches every source */
    public int source = Constants.SOURCE_ANY;

    /**
     * Snapshot of these filters for a single search request. The fragment keeps
     * mutating one shared instance for the next search, so an in-flight search
     * must work on its own copy instead of reading values that change under it.
     */
    public SearchFilters copy() {
        SearchFilters copy = new SearchFilters();
        copy.isModpack = isModpack;
        copy.projectType = projectType;
        copy.name = name;
        copy.mcVersion = mcVersion;
        copy.modloader = modloader;
        copy.source = source;
        return copy;
    }

    public String effectiveProjectType() {
        if (projectType != null && !projectType.isEmpty()) return projectType;
        return isModpack ? TYPE_MODPACK : TYPE_MOD;
    }
}
