package net.kdt.pojavlaunch.modloaders.modpacks;

import android.annotation.SuppressLint;
import android.content.Context;
import android.app.AlertDialog;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewStub;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.recyclerview.widget.RecyclerView;

import com.kdt.SimpleArrayAdapter;
import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.PojavApplication;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModpackApi;
import net.kdt.pojavlaunch.modloaders.modpacks.imagecache.ImageReceiver;
import net.kdt.pojavlaunch.modloaders.modpacks.imagecache.ModIconCache;
import net.kdt.pojavlaunch.modloaders.modpacks.models.Constants;
import net.kdt.pojavlaunch.modloaders.modpacks.models.ModDetail;
import net.kdt.pojavlaunch.modloaders.modpacks.models.ModItem;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchFilters;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchResult;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.progresskeeper.TaskCountListener;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Future;

public class ModItemAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> implements TaskCountListener {
    private static final ModItem[] MOD_ITEMS_EMPTY = new ModItem[0];
    private static final int VIEW_TYPE_MOD_ITEM = 0;
    private static final int VIEW_TYPE_LOADING = 1;

    /* Used when versions haven't loaded yet, default text to reduce layout shifting */
    private final SimpleArrayAdapter<String> mLoadingAdapter = new SimpleArrayAdapter<>(Collections.singletonList("Loading"));
    /* This my seem horribly inefficient but it is in fact the most efficient way without effectively writing a weak collection from scratch */
    private final Set<ViewHolder> mViewHolderSet = Collections.newSetFromMap(new WeakHashMap<>());
    private final ModIconCache mIconCache = new ModIconCache();
    private final SearchResultCallback mSearchResultCallback;
    private ModItem[] mModItems;
    private final ModpackApi mModpackApi;

    /* Cache for ever so slightly rounding the image for the corner not to stick out of the layout */
    private final float mCornerDimensionCache;

    private Future<?> mTaskInProgress;
    private SearchFilters mSearchFilters;
    private SearchResult mCurrentResult;
    private boolean mLastPage;
    private boolean mTasksRunning;
    private final boolean mModpackMode;


    public ModItemAdapter(Resources resources, ModpackApi api, SearchResultCallback callback) {
        this(resources, api, callback, true);
    }

    public ModItemAdapter(Resources resources, ModpackApi api, SearchResultCallback callback, boolean modpackMode) {
        mCornerDimensionCache = resources.getDimension(R.dimen._1sdp) / 250;
        mModpackApi = api;
        mModItems = new ModItem[]{};
        mSearchResultCallback = callback;
        mModpackMode = modpackMode;
    }

    public void performSearchQuery(SearchFilters searchFilters) {
        if(mTaskInProgress != null) {
            mTaskInProgress.cancel(true);
            mTaskInProgress = null;
        }
        this.mSearchFilters = searchFilters;
        this.mLastPage = false;
        // Snapshot the filters: the caller mutates the shared instance for the
        // next search while this task may still be reading it in the background.
        mTaskInProgress = new SelfReferencingFuture(new SearchApiTask(mSearchFilters.copy(), null))
                .startOnExecutor(PojavApplication.sExecutorService);
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup viewGroup, int viewType) {
        LayoutInflater layoutInflater = LayoutInflater.from(viewGroup.getContext());
        View view;
        switch (viewType) {
            case VIEW_TYPE_MOD_ITEM:
                // Create a new view, which defines the UI of the list item
                view = layoutInflater.inflate(R.layout.view_mod, viewGroup, false);
                return new ViewHolder(view);
            case VIEW_TYPE_LOADING:
                // Create a new view, which is actually just the progress bar
                view = layoutInflater.inflate(R.layout.view_loading, viewGroup, false);
                return new LoadingViewHolder(view);
            default:
                throw new RuntimeException("Unimplemented view type!");
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        switch (getItemViewType(position)) {
            case VIEW_TYPE_MOD_ITEM:
                ((ModItemAdapter.ViewHolder)holder).setStateLimited(mModItems[position]);
                break;
            case VIEW_TYPE_LOADING:
                loadMoreResults();
                break;
            default:
                throw new RuntimeException("Unimplemented view type!");
        }
    }

    @Override
    public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
        super.onViewRecycled(holder);
        if(holder instanceof ViewHolder) {
            ((ViewHolder) holder).clearThumbnail();
        }
    }

    @Override
    public int getItemCount() {
        if(mLastPage || mModItems.length == 0) return mModItems.length;
        return mModItems.length+1;
    }

    private void loadMoreResults() {
        if(mTaskInProgress != null) return;
        mTaskInProgress = new SelfReferencingFuture(new SearchApiTask(mSearchFilters.copy(), mCurrentResult))
                .startOnExecutor(PojavApplication.sExecutorService);
    }

    @Override
    public int getItemViewType(int position) {
        if(position < mModItems.length) return VIEW_TYPE_MOD_ITEM;
        return VIEW_TYPE_LOADING;
    }

    @Override
    public void onUpdateTaskCount(int taskCount) {
        Tools.runOnUiThread(()->{
            mTasksRunning = taskCount != 0;
            for(ViewHolder viewHolder : mViewHolderSet) {
                viewHolder.updateInstallButtonState();
            }
        });
    }


    /**
     * Basic viewholder with expension capabilities
     */
    public class ViewHolder extends RecyclerView.ViewHolder {

        private ModDetail mModDetail = null;
        private ModItem mModItem = null;
        private final TextView mTitle, mDescription;
        private final ImageView mIconView, mSourceView;
        private View mExtendedLayout;
        private Spinner mExtendedSpinner;
        private Button mExtendedButton;
        private TextView mExtendedErrorTextView;
        private Future<?> mExtensionFuture;
        private Bitmap mThumbnailBitmap;
        private ImageReceiver mImageReceiver;
        private boolean mInstallEnabled;

        /* Used to display available versions of the mod(pack) */
        private final SimpleArrayAdapter<String> mVersionAdapter = new SimpleArrayAdapter<>(null);
        /* Spinner position -> original ModDetail version index (used when we filter/reorder by MC version). */
        private int[] mDisplayedToOriginalIndex;

        public ViewHolder(View view) {
            super(view);
            mViewHolderSet.add(this);
            view.setOnClickListener(v -> {
                if(!hasExtended()){
                    // Inflate the ViewStub
                    mExtendedLayout = ((ViewStub)v.findViewById(R.id.mod_limited_state_stub)).inflate();
                    mExtendedButton = mExtendedLayout.findViewById(R.id.mod_extended_select_version_button);
                    mExtendedSpinner = mExtendedLayout.findViewById(R.id.mod_extended_version_spinner);
                    mExtendedErrorTextView = mExtendedLayout.findViewById(R.id.mod_extended_error_textview);

                    mExtendedButton.setOnClickListener(v1 -> {
                        int sel = mExtendedSpinner.getSelectedItemPosition();
                        int original = (mDisplayedToOriginalIndex != null && sel >= 0 && sel < mDisplayedToOriginalIndex.length)
                                ? mDisplayedToOriginalIndex[sel] : sel;
                        if(mModpackMode) {
                            mModpackApi.handleInstallation(
                                    mExtendedButton.getContext().getApplicationContext(),
                                    mModDetail,
                                    original);
                        } else {
                            confirmAndInstallMod(mExtendedButton.getContext(), mModDetail, original);
                        }
                    });
                    mExtendedSpinner.setAdapter(mLoadingAdapter);
                } else {
                    if(isExtended()) closeDetailedView();
                    else openDetailedView();
                }

                if(isExtended() && mModDetail == null && mExtensionFuture == null) { // only reload if no reloads are in progress
                    setDetailedStateDefault();
                    /*
                     * Why do we do this?
                     * The reason is simple: multithreading is difficult as hell to manage
                     * Let me explain:
                     */
                    mExtensionFuture = new SelfReferencingFuture(myFuture -> {
                        /*
                         * While we are sitting in the function below doing networking, the view might have already gotten recycled.
                         * If we didn't use a Future, we would have extended a ViewHolder with completely unrelated content
                         * or with an error that has never actually happened
                         */
                        mModDetail = mModpackApi.getModDetails(mModItem);
                        System.out.println(mModDetail);
                        Tools.runOnUiThread(() -> {
                            /*
                             * Once we enter here, the state we're in is already defined - no view shuffling can happen on the UI
                             * thread while we are on the UI thread ourselves. If we were cancelled, this means that the future
                             * we were supposed to have no longer makes sense, so we return and do not alter the state (since we might
                             * alter the state of an unrelated item otherwise)
                             */
                            if(myFuture.isCancelled()) return;
                            /*
                             * We do not null the future before returning since this field might already belong to a different item with its
                             * own Future, which we don't want to interfere with.
                             * But if the future is not cancelled, it is the right one for this ViewHolder, and we don't need it anymore, so
                             * let's help GC clean it up once we exit!
                             */
                            mExtensionFuture = null;
                            setStateDetailed(mModDetail);
                        });
                    }).startOnExecutor(PojavApplication.sExecutorService);
                }
            });

            mTitle = view.findViewById(R.id.mod_title_textview);
            mDescription = view.findViewById(R.id.mod_body_textview);
            mIconView = view.findViewById(R.id.mod_thumbnail_imageview);
            mSourceView = view.findViewById(R.id.mod_source_imageview);
        }

        private void confirmAndInstallMod(Context context, ModDetail modDetail, int selectedVersion) {
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.global_waiting);
            final Context appContext = context.getApplicationContext();
            PojavApplication.sExecutorService.execute(() -> {
                List<PlannedDependency> plan = Collections.emptyList();
                String planError = null;
                try {
                    LauncherProfiles.load();
                    MinecraftProfile profile = LauncherProfiles.mainProfileJson.profiles.get(LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, ""));
                    if(profile == null) profile = LauncherProfiles.getCurrentProfile();
                    String mcVersion = Tools.getMcVersionFromProfile(profile);
                    String modloader = Tools.getModLoaderFromProfile(profile);
                    plan = collectRequiredDependenciesPlan(modDetail, selectedVersion, mcVersion, modloader);
                } catch (Exception e) {
                    planError = e.getMessage();
                }
                final List<PlannedDependency> finalPlan = plan;
                final String finalPlanError = planError;
                Tools.runOnUiThread(() -> {
                    ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                    String mainName = modDetail.versionNames[selectedVersion];
                    StringBuilder deps = new StringBuilder();
                    if (finalPlan.isEmpty()) {
                        if (finalPlanError != null) deps.append("- (failed to resolve dependencies: ").append(finalPlanError).append(")");
                    } else {
                        for (PlannedDependency dep : finalPlan) {
                            if (deps.length() > 0) deps.append('\n');
                            deps.append("- ").append(dep.name);
                        }
                    }
                    String message = finalPlan.isEmpty() && finalPlanError == null
                            ? context.getString(R.string.mod_download_confirm_message_no_deps, mainName)
                            : context.getString(R.string.mod_download_confirm_message, mainName,
                                deps.length() == 0 ? "- (none)" : deps.toString());
                    new AlertDialog.Builder(context)
                            .setTitle(R.string.mod_download_confirm_title)
                            .setMessage(message)
                            .setPositiveButton(R.string.mod_download_confirm_positive, (d, w) -> installModToCurrentInstance(appContext, modDetail, selectedVersion, finalPlan))
                            .setNegativeButton(R.string.mod_download_confirm_negative, null)
                            .show();
                });
            });
        }

        private void installModToCurrentInstance(Context appContext, ModDetail modDetail, int selectedVersion, List<PlannedDependency> plannedDeps) {
            ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, 0, R.string.global_waiting);
            PojavApplication.sExecutorService.execute(() -> {
                try {
                    LauncherProfiles.load();
                    MinecraftProfile profile = LauncherProfiles.mainProfileJson.profiles.get(LauncherPreferences.DEFAULT_PREF.getString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, ""));
                    if(profile == null) profile = LauncherProfiles.getCurrentProfile();
                    File gameDir = Tools.getGameDirPath(profile);
                    String projectType = (mSearchFilters != null) ? mSearchFilters.effectiveProjectType() : SearchFilters.TYPE_MOD;
                    String targetDirName = "mods";
                    if (SearchFilters.TYPE_RESOURCEPACK.equals(projectType)) targetDirName = "resourcepacks";
                    else if (SearchFilters.TYPE_SHADER.equals(projectType)) targetDirName = "shaderpacks";
                    File modsDir = new File(gameDir, targetDirName);
                    if(!modsDir.exists() && !modsDir.mkdirs()) throw new IOException("Failed to create " + targetDirName + " directory");
                    String url = modDetail.versionUrls[selectedVersion];
                    File out = new File(modsDir, resolveModFileName(url, modDetail.versionNames[selectedVersion]));
                    DownloadUtils.downloadFileMonitored(url, out, new byte[8192],
                            // mod_download_progress uses %.2f (MB): curr/max are ints (bytes),
                            // so they must be converted to doubles first or String.format
                            // throws IllegalFormatConversionException (f != Integer).
                            (curr, max) -> ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, (int) Math.max((max > 0 ? curr*100/max : 0),0), R.string.mod_download_progress, curr / 1048576.0, max / 1048576.0));
                    // Download required dependencies resolved/confirmed by the user.
                    int downloadedDeps = 0;
                    try {
                        downloadedDeps = downloadPlannedDependencies(modsDir, plannedDeps);
                    } catch (Exception depError) {
                        System.out.println("Failed to download some mod dependencies: " + depError);
                    }
                    ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                    final int depCount = downloadedDeps;
                    Tools.runOnUiThread(() -> Toast.makeText(appContext, depCount > 0
                            ? appContext.getString(R.string.mod_download_success_with_deps, out.getName(), depCount)
                            : appContext.getString(R.string.mod_download_success, out.getName()), Toast.LENGTH_LONG).show());
                } catch (Exception e) {
                    ProgressLayout.clearProgress(ProgressLayout.INSTALL_MODPACK);
                    Tools.showErrorRemote(appContext, R.string.mod_download_failed, e);
                }
            });
        }

        private String resolveModFileName(String url, String rawName) {
            // Prefer the real filename from the download URL. versionNames are
            // human display names (e.g. Modrinth's "Simple Voice Chat 2.6.28 - 1.8.8
            // ... 26.4.1") which can exceed filesystem name limits (ENAMETOOLONG).
            String fromUrl = null;
            if(url != null) {
                try {
                    String path = new java.net.URL(url).getPath();
                    if(path != null) {
                        int slash = path.lastIndexOf('/');
                        String last = slash >= 0 ? path.substring(slash + 1) : path;
                        if(!last.isEmpty()) fromUrl = java.net.URLDecoder.decode(last, "UTF-8");
                    }
                } catch (Exception ignored) {}
            }
            String projectType = (mSearchFilters != null) ? mSearchFilters.effectiveProjectType() : SearchFilters.TYPE_MOD;
            boolean expectJar = SearchFilters.TYPE_MOD.equals(projectType) || SearchFilters.TYPE_MODPACK.equals(projectType);
            return sanitizeModFileName(fromUrl != null ? fromUrl : rawName, expectJar);
        }

        private String sanitizeModFileName(String rawName, boolean expectJar) {
            String name = rawName == null ? "mod" : rawName;
            String fileName = name.replaceAll("[^a-zA-Z0-9._-]", "_");
            String lower = fileName.toLowerCase(java.util.Locale.ROOT);
            boolean hasKnownExt = lower.endsWith(".jar") || lower.endsWith(".zip") || lower.endsWith(".mrpack");
            if(expectJar && !lower.endsWith(".jar")) fileName += ".jar";
            else if(!expectJar && !hasKnownExt) fileName += ".zip";
            // Keep the name within common filesystem limits (255 bytes is the usual
            // per-component max; stay well under it). Preserve the extension.
            final int MAX = 120;
            if(fileName.length() > MAX) {
                int dot = fileName.lastIndexOf('.');
                String ext = (dot > 0) ? fileName.substring(dot) : "";
                String base = fileName.substring(0, fileName.length() - ext.length());
                int keep = Math.max(1, MAX - ext.length());
                fileName = base.substring(0, Math.min(base.length(), keep)) + ext;
            }
            return fileName;
        }

        /** Modrinth: dependency_type "required". CurseForge: relationType 3 = RequiredDependency. */
        private boolean isRequiredDependency(ModDetail.Dependencies dep, int apiSource) {
            if(apiSource == Constants.SOURCE_CURSEFORGE) return "3".equals(dep.dependency_type);
            return "required".equalsIgnoreCase(dep.dependency_type);
        }

        /** Pick the dependency version matching this instance (pinned version id wins). */
        private int pickDependencyVersion(ModDetail depDetail, ModDetail.Dependencies dep, String mcVersion, String modloader) {
            if(depDetail.versionUrls == null || depDetail.versionUrls.length == 0) return -1;
            if(dep.version_id != null && depDetail.versionIds != null) {
                for(int i = 0; i < depDetail.versionIds.length; i++) {
                    if(dep.version_id.equals(depDetail.versionIds[i])) return i;
                }
            }
            boolean hasMcMatch = false;
            if(mcVersion != null && depDetail.mcVersionNames != null) {
                for(int i = 0; i < depDetail.versionUrls.length && i < depDetail.mcVersionNames.length; i++) {
                    if((mcVersion.equals(depDetail.mcVersionNames[i]) || containsVersionToken(depDetail.mcVersionNames[i], mcVersion))) { hasMcMatch = true; break; }
                }
            }
            int best = -1, bestScore = Integer.MIN_VALUE;
            for(int i = 0; i < depDetail.versionUrls.length; i++) {
                boolean mcMatches = mcVersion != null && depDetail.mcVersionNames != null && i < depDetail.mcVersionNames.length
                        && (mcVersion.equals(depDetail.mcVersionNames[i]) || containsVersionToken(depDetail.mcVersionNames[i], mcVersion));
                if(hasMcMatch && !mcMatches) continue;
                int score = 0;
                if(mcMatches) score += 2;
                if(modloader != null && depDetail.versionNames != null && i < depDetail.versionNames.length
                        && depDetail.versionNames[i] != null
                        && depDetail.versionNames[i].toLowerCase(java.util.Locale.ROOT).contains(modloader)) score += 1;
                if(score > bestScore) {
                    bestScore = score;
                    best = i;
                }
            }
            return best != -1 ? best : 0;
        }

        private class PlannedDependency {
            final ModDetail detail;
            final int versionIndex;
            final String name;
            PlannedDependency(ModDetail detail, int versionIndex, String name) {
                this.detail = detail; this.versionIndex = versionIndex; this.name = name;
            }
        }

        /**
         * Resolve required dependencies (transitively) for confirmation display.
         * No files are downloaded here.
         */
        private List<PlannedDependency> collectRequiredDependenciesPlan(ModDetail rootDetail, int rootVersion, String mcVersion, String modloader) {
            List<PlannedDependency> plan = new ArrayList<>();
            if(rootDetail.dependencies == null || rootVersion < 0 || rootVersion >= rootDetail.dependencies.length
                    || rootDetail.dependencies[rootVersion] == null) return plan;
            Deque<ModDetail.Dependencies[]> queue = new ArrayDeque<>();
            Set<String> seenProjectIds = new HashSet<>();
            seenProjectIds.add(rootDetail.id);
            queue.add(rootDetail.dependencies[rootVersion]);
            while(!queue.isEmpty() && seenProjectIds.size() <= 25) {
                for(ModDetail.Dependencies dep : queue.poll()) {
                    if(dep == null || dep.project_id == null || seenProjectIds.contains(dep.project_id)) continue;
                    if(!isRequiredDependency(dep, rootDetail.apiSource)) continue;
                    seenProjectIds.add(dep.project_id);
                    try {
                        ModItem depItem = new ModItem(rootDetail.apiSource, false, dep.project_id, null, null, null);
                        ModDetail depDetail = mModpackApi.getModDetails(depItem);
                        if(depDetail == null) continue;
                        int depIndex = pickDependencyVersion(depDetail, dep, mcVersion, modloader);
                        if(depIndex < 0) continue;
                        String name = (depDetail.versionNames != null && depIndex < depDetail.versionNames.length && depDetail.versionNames[depIndex] != null)
                                ? depDetail.versionNames[depIndex]
                                : (depDetail.title != null ? depDetail.title : dep.project_id);
                        plan.add(new PlannedDependency(depDetail, depIndex, name));
                        if(depDetail.dependencies != null && depIndex < depDetail.dependencies.length
                                && depDetail.dependencies[depIndex] != null) {
                            queue.add(depDetail.dependencies[depIndex]);
                        }
                    } catch (Exception depError) {
                        System.out.println("Failed to resolve dependency " + dep.project_id + ": " + depError);
                    }
                }
            }
            return plan;
        }

        /**
         * Download a previously resolved dependency plan. Returns how many files
         * were actually downloaded (skips existing files).
         */
        private int downloadPlannedDependencies(File modsDir, List<PlannedDependency> plannedDeps) throws Exception {
            if(plannedDeps == null || plannedDeps.isEmpty()) return 0;
            int downloaded = 0;
            for(PlannedDependency dep : plannedDeps) {
                if(dep == null || dep.detail == null) continue;
                if(dep.versionIndex < 0 || dep.detail.versionUrls == null || dep.versionIndex >= dep.detail.versionUrls.length) continue;
                String depUrl = dep.detail.versionUrls[dep.versionIndex];
                File depOut = new File(modsDir, resolveModFileName(depUrl, dep.detail.versionNames[dep.versionIndex]));
                if(!depOut.exists()) {
                    DownloadUtils.downloadFileMonitored(depUrl, depOut, new byte[8192],
                            (curr, max) -> ProgressLayout.setProgress(ProgressLayout.INSTALL_MODPACK, (int) Math.max((max > 0 ? curr*100/max : 0),0), R.string.mod_download_progress, curr / 1048576.0, max / 1048576.0));
                    downloaded++;
                }
            }
            return downloaded;
        }
        public void setStateLimited(ModItem item) {
            mModDetail = null;
            mModItem = item;
            closeDetailedView();
            mTitle.setText(item.title);
            mDescription.setText(item.description);

            // If there is an extension future in progress, cancel it to prevent
            // the future from extending a recycled view holder
            if(mExtensionFuture != null) {
                mExtensionFuture.cancel(true);
                mExtensionFuture = null;
            }

            // Cancel the previous item's icon request and drop its thumbnail.
            // Without this, a stale async callback could leave the previous
            // mod's icon on this recycled row.
            clearThumbnail();

            if(item.imageUrl != null) {
                mIconView.setVisibility(View.VISIBLE);
                mIconView.setImageResource(R.drawable.ic_download);
                final ModItem boundItem = item;
                mImageReceiver = bm -> Tools.runOnUiThread(() -> {
                    if(mModItem != boundItem) {
                        // Row was rebound to another mod while this icon was
                        // loading; this bitmap is not needed anymore.
                        if(bm != null) bm.recycle();
                        return;
                    }
                    mImageReceiver = null;
                    mThumbnailBitmap = bm;
                    setThumbnail(bm);
                });
                // The cache tag must be per-mod (apiSource_id), NOT the adapter
                // position. A position tag ("0", "1", ...) makes the disk cache
                // return the first search's icon for that row on every search.
                mIconCache.getImage(mImageReceiver, item.getIconCacheTag(), item.imageUrl);
            }else {
                mIconView.setVisibility(View.GONE);
                mIconView.setImageDrawable(null);
                mImageReceiver = null;
            }

            mSourceView.setImageResource(getSourceDrawable(item.apiSource));
        }

        private void clearThumbnail() {
            if(mImageReceiver != null) {
                mIconCache.cancelImage(mImageReceiver);
                mImageReceiver = null;
            }
            if(mThumbnailBitmap != null) {
                mIconView.setImageBitmap(null);
                mThumbnailBitmap.recycle();
                mThumbnailBitmap = null;
            }
        }

        private void setThumbnail(Bitmap bm) {
            if(bm == null) {
                mIconView.setImageResource(R.drawable.ic_download);
                return;
            }
            RoundedBitmapDrawable drawable = RoundedBitmapDrawableFactory.create(mIconView.getResources(), bm);
            drawable.setCornerRadius(bm.getHeight() * mCornerDimensionCache);
            mIconView.setImageDrawable(drawable);
        }

        private void openDetailedView() {
            if(mExtendedLayout != null) mExtendedLayout.setVisibility(View.VISIBLE);
            if(mModDetail != null) setStateDetailed(mModDetail);
        }

        private void closeDetailedView() {
            if(mExtendedLayout != null) mExtendedLayout.setVisibility(View.GONE);
        }

        private boolean hasExtended() {
            return mExtendedLayout != null;
        }

        private boolean isExtended() {
            return mExtendedLayout != null && mExtendedLayout.getVisibility() == View.VISIBLE;
        }

        private void setStateDetailed(ModDetail modDetail) {
            setState(modDetail, true);
        }
        private void setDetailedStateDefault() {
            setState(null, false);
        }

        private void setState(ModDetail modDetail, boolean isReady) {
            mDisplayedToOriginalIndex = null;
            if(modDetail == null || modDetail.versionNames == null) {
                mVersionAdapter.setObjects(null);
            } else {
                String wantedMc = mSearchFilters != null ? mSearchFilters.mcVersion : null;
                // If a MC version filter is active and at least one version matches it,
                // show only matching versions (prevents wrong-MC picks like "26.4").
                java.util.ArrayList<String> names = new java.util.ArrayList<>();
                java.util.ArrayList<Integer> indices = new java.util.ArrayList<>();
                boolean hasMcMatch = false;
                if(wantedMc != null) {
                    for(int i = 0; i < modDetail.versionNames.length; i++) {
                        String mc = (modDetail.mcVersionNames != null && i < modDetail.mcVersionNames.length)
                                ? modDetail.mcVersionNames[i] : null;
                        String name = modDetail.versionNames[i];
                        if((wantedMc.equals(mc) || (mc != null && containsVersionToken(mc, wantedMc))) || (name != null && containsVersionToken(name, wantedMc))) {
                            hasMcMatch = true;
                            break;
                        }
                    }
                }
                for(int i = 0; i < modDetail.versionNames.length; i++) {
                    String mc = (modDetail.mcVersionNames != null && i < modDetail.mcVersionNames.length)
                            ? modDetail.mcVersionNames[i] : null;
                    String name = modDetail.versionNames[i];
                    boolean mcMatches = wantedMc != null && ((wantedMc.equals(mc) || (mc != null && containsVersionToken(mc, wantedMc))) || (name != null && containsVersionToken(name, wantedMc)));
                    if(hasMcMatch && !mcMatches) continue;
                    names.add(name);
                    indices.add(i);
                }
                if(names.isEmpty()) { // fallback
                    for(int i = 0; i < modDetail.versionNames.length; i++) {
                        names.add(modDetail.versionNames[i]);
                        indices.add(i);
                    }
                }
                mDisplayedToOriginalIndex = new int[indices.size()];
                for(int i = 0; i < indices.size(); i++) mDisplayedToOriginalIndex[i] = indices.get(i);
                mVersionAdapter.setObjects(names);
            }
            mExtendedSpinner.setAdapter(mVersionAdapter);
            if(modDetail != null) {
                // Preselect the file that matches this instance (from the active
                // search filters, which default to the instance version/loader in
                // mod mode) instead of always the first/newest version offered.
                int bestOriginal = pickBestVersionIndex(modDetail);
                int bestDisplayed = 0;
                if(mDisplayedToOriginalIndex != null) {
                    for(int i = 0; i < mDisplayedToOriginalIndex.length; i++) {
                        if(mDisplayedToOriginalIndex[i] == bestOriginal) { bestDisplayed = i; break; }
                    }
                }
                mExtendedSpinner.setSelection(bestDisplayed);
            }
            setInstallEnabled(isReady);
            mExtendedErrorTextView.setVisibility(isReady || modDetail != null ? View.GONE : View.VISIBLE);
        }

        /** Index of the version best matching the active filters (exact MC version wins, then name matches). */
        private int pickBestVersionIndex(ModDetail modDetail) {
            if(modDetail.versionNames == null || modDetail.versionNames.length == 0) return -1;
            String wantedMc = mSearchFilters != null ? mSearchFilters.mcVersion : null;
            String wantedLoader = mSearchFilters != null ? mSearchFilters.modloader : null;

            // If any version explicitly matches the requested MC version, only pick among those.
            boolean hasMcMatch = false;
            if(wantedMc != null) {
                for(int i = 0; i < modDetail.versionNames.length; i++) {
                    String mc = (modDetail.mcVersionNames != null && i < modDetail.mcVersionNames.length)
                            ? modDetail.mcVersionNames[i] : null;
                    String name = modDetail.versionNames[i];
                    if((wantedMc.equals(mc) || (mc != null && containsVersionToken(mc, wantedMc))) || (name != null && containsVersionToken(name, wantedMc))) {
                        hasMcMatch = true;
                        break;
                    }
                }
            }

            int best = 0, bestScore = Integer.MIN_VALUE;
            for(int i = 0; i < modDetail.versionNames.length; i++) {
                int score = 0;
                String mc = (modDetail.mcVersionNames != null && i < modDetail.mcVersionNames.length)
                        ? modDetail.mcVersionNames[i] : null;
                String name = modDetail.versionNames[i];
                boolean mcMatches = wantedMc != null && ((wantedMc.equals(mc) || (mc != null && containsVersionToken(mc, wantedMc))) || (name != null && containsVersionToken(name, wantedMc)));
                if(hasMcMatch && !mcMatches) continue; // never pick wrong MC version when a matching one exists

                if(wantedMc != null) {
                    if((wantedMc.equals(mc) || (mc != null && containsVersionToken(mc, wantedMc)))) score += 4;
                    if(name != null && containsVersionToken(name, wantedMc)) score += 2;
                }
                if(wantedLoader != null && name != null
                        && name.toLowerCase(java.util.Locale.ROOT).contains(wantedLoader.toLowerCase(java.util.Locale.ROOT))) score += 1;
                if(score > bestScore) {
                    bestScore = score;
                    best = i;
                }
            }
            return best;
        }

        private boolean containsVersionToken(String haystack, String version) {
            int idx = haystack.indexOf(version);
            while (idx >= 0) {
                int before = idx - 1;
                int after = idx + version.length();
                boolean beforeOk = before < 0 || !Character.isDigit(haystack.charAt(before));
                boolean afterOk = after >= haystack.length() || !Character.isDigit(haystack.charAt(after));
                if (beforeOk && afterOk) return true;
                idx = haystack.indexOf(version, idx + 1);
            }
            return false;
        }

        private int getSourceDrawable(int apiSource) {
            switch (apiSource) {
                case Constants.SOURCE_CURSEFORGE:
                    return R.drawable.ic_curseforge;
                case Constants.SOURCE_MODRINTH:
                    return R.drawable.ic_modrinth;
                default:
                    throw new RuntimeException("Unknown API source");
            }
        }

        private void setInstallEnabled(boolean enabled) {
            mInstallEnabled = enabled;
            updateInstallButtonState();
        }

        private void updateInstallButtonState() {
            if(mExtendedButton != null)
                mExtendedButton.setEnabled(mInstallEnabled && !mTasksRunning);
        }
    }

    /**
     * The view holder used to hold the progress bar at the end of the list
     */
    private static class LoadingViewHolder extends RecyclerView.ViewHolder {
        public LoadingViewHolder(View view) {
            super(view);
        }
    }

    private class SearchApiTask implements SelfReferencingFuture.FutureInterface {
        private final SearchFilters mSearchFilters;
        private final SearchResult mPreviousResult;

        private SearchApiTask(SearchFilters searchFilters, SearchResult previousResult) {
            this.mSearchFilters = searchFilters;
            this.mPreviousResult = previousResult;
        }

        @SuppressLint("NotifyDataSetChanged")
        @Override
        public void run(Future<?> myFuture) {
            ModItem[] prevModItems = mModItems;
            SearchResult result = mModpackApi.searchMod(mSearchFilters, mPreviousResult);
            ModItem[] newModItems = result != null ? result.results : null;
            boolean isPagination = mPreviousResult != null;
            ModItem[] resultModItems;
            boolean lastPage;
            boolean showNoResults;
            if(newModItems == null) {
                // Search failed (network/API error). Keep whatever is already
                // on screen instead of blanking the list.
                resultModItems = isPagination ? prevModItems : null;
                lastPage = true;
                showNoResults = false;
            }else if(newModItems.length == 0) {
                if(isPagination) {
                    // End of results: keep the items already shown. Replacing
                    // them with an empty array here blanked the whole browser
                    // as soon as pagination ran past the last page.
                    resultModItems = prevModItems;
                    showNoResults = false;
                }else {
                    resultModItems = MOD_ITEMS_EMPTY;
                    showNoResults = true;
                }
                lastPage = true;
            }else if(isPagination && prevModItems != null) {
                resultModItems = new ModItem[newModItems.length + prevModItems.length];
                System.arraycopy(prevModItems, 0, resultModItems, 0, prevModItems.length);
                System.arraycopy(newModItems, 0, resultModItems, prevModItems.length, newModItems.length);
                lastPage = false;
                showNoResults = false;
            }else {
                resultModItems = newModItems;
                lastPage = false;
                showNoResults = false;
            }
            Tools.runOnUiThread(()->{
                if(myFuture.isCancelled()) return;
                mTaskInProgress = null;
                mCurrentResult = result;
                mLastPage = lastPage;
                if(resultModItems != null) {
                    mModItems = resultModItems;
                    notifyDataSetChanged();
                    if(showNoResults) {
                        mSearchResultCallback.onSearchError(SearchResultCallback.ERROR_NO_RESULTS);
                    }else {
                        mSearchResultCallback.onSearchFinished();
                    }
                }else {
                    // A single-source search that produced nothing means that
                    // source failed (e.g. CurseForge without an API key in
                    // this build); say so instead of a generic failure.
                    mSearchResultCallback.onSearchError(mSearchFilters.source != Constants.SOURCE_ANY
                            ? SearchResultCallback.ERROR_SOURCE_UNAVAILABLE
                            : SearchResultCallback.ERROR_INTERNAL);
                }
            });
        }
    }

    public interface SearchResultCallback {
        int ERROR_INTERNAL = 0;
        int ERROR_NO_RESULTS = 1;
        int ERROR_SOURCE_UNAVAILABLE = 2;
        void onSearchFinished();
        void onSearchError(int error);
    }
}
