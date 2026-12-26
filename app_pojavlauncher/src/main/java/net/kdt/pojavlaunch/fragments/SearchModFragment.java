package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.math.MathUtils;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.modloaders.modpacks.ModItemAdapter;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CommonApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModpackApi;
import net.kdt.pojavlaunch.modloaders.modpacks.models.Constants;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchFilters;
import net.kdt.pojavlaunch.profiles.VersionSelectorDialog;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;

public class SearchModFragment extends Fragment implements ModItemAdapter.SearchResultCallback {

    public static final String TAG = "SearchModFragment";
    public static final String ARG_MODE_MOD = "mode_mod";
    public static final String ARG_MC_VERSION = "mc_version";
    public static final String ARG_MODLOADER = "modloader";
    public static final String ARG_INSTANCE_NAME = "instance_name";

    private View mOverlay;
    private float mOverlayTopCache; // Padding cache reduce resource lookup

    private final RecyclerView.OnScrollListener mOverlayPositionListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
            mOverlay.setY(MathUtils.clamp(mOverlay.getY() - dy, -mOverlay.getHeight(), mOverlayTopCache));
        }
    };

    private EditText mSearchEditText;
    private ImageButton mFilterButton;
    private RecyclerView mRecyclerview;
    private ModItemAdapter mModItemAdapter;
    private ProgressBar mSearchProgressBar;
    private TextView mStatusTextView;
    private TextView mVanillaWarningText;
    private ColorStateList mDefaultTextColor;

    private ModpackApi modpackApi;

    private final SearchFilters mSearchFilters;
    private boolean mModeMod = false;

    public SearchModFragment(){
        super(R.layout.fragment_mod_search);
        mSearchFilters = new SearchFilters();
        mSearchFilters.isModpack = true;
        mSearchFilters.projectType = SearchFilters.TYPE_MODPACK;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        modpackApi = new CommonApi(context.getString(R.string.curseforge_api_key));
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        Bundle args = getArguments();
        if(args != null) {
            mModeMod = args.getBoolean(ARG_MODE_MOD, false);
            mSearchFilters.isModpack = !mModeMod;
            mSearchFilters.projectType = mModeMod ? SearchFilters.TYPE_MOD : SearchFilters.TYPE_MODPACK;
            mSearchFilters.mcVersion = args.getString(ARG_MC_VERSION);
            mSearchFilters.modloader = args.getString(ARG_MODLOADER);
        }

        // You can only access resources after attaching to current context
        mModItemAdapter = new ModItemAdapter(getResources(), modpackApi, this, !mModeMod);
        ProgressKeeper.addTaskCountListener(mModItemAdapter);
        mOverlayTopCache = getResources().getDimension(R.dimen.fragment_padding_medium);

        mOverlay = view.findViewById(R.id.search_mod_overlay);
        mSearchEditText = view.findViewById(R.id.search_mod_edittext);
        mSearchProgressBar = view.findViewById(R.id.search_mod_progressbar);
        mRecyclerview = view.findViewById(R.id.search_mod_list);
        mStatusTextView = view.findViewById(R.id.search_mod_status_text);
        mFilterButton = view.findViewById(R.id.search_mod_filter);
        mVanillaWarningText = view.findViewById(R.id.search_mod_vanilla_warning);

        mDefaultTextColor = mStatusTextView.getTextColors();

        mRecyclerview.setLayoutManager(new LinearLayoutManager(getContext()));
        mRecyclerview.setAdapter(mModItemAdapter);

        mRecyclerview.addOnScrollListener(mOverlayPositionListener);

        mSearchEditText.setOnEditorActionListener((v, actionId, event) -> {
            searchMods(mSearchEditText.getText().toString());
            mSearchEditText.clearFocus();
            return false;
        });

        mOverlay.post(()->{
           int overlayHeight = mOverlay.getHeight();
           mRecyclerview.setPadding(mRecyclerview.getPaddingLeft(),
                   mRecyclerview.getPaddingTop() + overlayHeight,
                   mRecyclerview.getPaddingRight(),
                   mRecyclerview.getPaddingBottom());
        });
        mFilterButton.setOnClickListener(v -> displayFilterDialog());

        if(mModeMod) {
            mSearchEditText.setHint(R.string.hint_search_mod);
            if(mSearchFilters.modloader == null || mSearchFilters.modloader.isEmpty()) {
                mOverlay.setVisibility(View.GONE);
                mRecyclerview.setVisibility(View.GONE);
                mSearchProgressBar.setVisibility(View.GONE);
                mStatusTextView.setVisibility(View.GONE);
                mVanillaWarningText.setVisibility(View.VISIBLE);
                String name = args != null ? args.getString(ARG_INSTANCE_NAME, "") : "";
                mVanillaWarningText.setText(getString(R.string.mods_vanilla_instance_warning, name == null ? "" : name));
                return;
            }
        }

        searchMods(null);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        ProgressKeeper.removeTaskCountListener(mModItemAdapter);
        mRecyclerview.removeOnScrollListener(mOverlayPositionListener);
    }

    @Override
    public void onSearchFinished() {
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.GONE);
    }

    @Override
    public void onSearchError(int error) {
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.VISIBLE);
        switch (error) {
            case ERROR_INTERNAL:
                mStatusTextView.setTextColor(Color.RED);
                mStatusTextView.setText(mModeMod ? R.string.search_mod_error : R.string.search_modpack_error);
                break;
            case ERROR_NO_RESULTS:
                mStatusTextView.setTextColor(mDefaultTextColor);
                mStatusTextView.setText(mModeMod ? R.string.search_mod_no_result : R.string.search_modpack_no_result);
                break;
            case ERROR_SOURCE_UNAVAILABLE:
                mStatusTextView.setTextColor(Color.RED);
                mStatusTextView.setText(R.string.search_mod_source_unavailable);
                break;
        }
    }

    private void searchMods(String name) {
        mSearchProgressBar.setVisibility(View.VISIBLE);
        mSearchFilters.name = name == null ? "" : name;
        // A fresh search replaces the whole list: jump back to the top (this
        // also restores the search overlay if it was scrolled away) instead of
        // leaving the view stranded at the old scroll position.
        if(mRecyclerview != null) mRecyclerview.scrollToPosition(0);
        mModItemAdapter.performSearchQuery(mSearchFilters);
    }

    private void displayFilterDialog() {
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(R.layout.dialog_mod_filters)
                .create();

        // setup the view behavior
        dialog.setOnShowListener(dialogInterface -> {
            TextView mSelectedVersion = dialog.findViewById(R.id.search_mod_selected_mc_version_textview);
            Button mSelectVersionButton = dialog.findViewById(R.id.search_mod_mc_version_button);
            Button mApplyButton = dialog.findViewById(R.id.search_mod_apply_filters);
            Spinner mSourceSpinner = dialog.findViewById(R.id.search_mod_source_spinner);
            Spinner mLoaderSpinner = dialog.findViewById(R.id.search_mod_loader_spinner);
            Spinner mTypeSpinner = dialog.findViewById(R.id.search_mod_type_spinner);
            View mLoaderLabel = dialog.findViewById(R.id.search_mod_loader_label);
            View mTypeLabel = dialog.findViewById(R.id.search_mod_type_label);

            assert mSelectVersionButton != null;
            assert mSelectedVersion != null;
            assert mApplyButton != null;
            assert mSourceSpinner != null;
            assert mLoaderSpinner != null;
            assert mTypeSpinner != null;

            // Setup the expendable list behavior
            mSelectVersionButton.setOnClickListener(v -> VersionSelectorDialog.open(v.getContext(), true, (id, snapshot)-> mSelectedVersion.setText(id)));

            // Source filter: search both hosts, or only Modrinth / only CurseForge.
            // Values are the Constants source ids.
            final int[] sourceValues = {Constants.SOURCE_ANY, Constants.SOURCE_MODRINTH, Constants.SOURCE_CURSEFORGE};
            String[] sourceLabels = {
                    getString(R.string.search_filter_any_source),
                    getString(R.string.search_filter_modrinth),
                    getString(R.string.search_filter_curseforge)};
            mSourceSpinner.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, sourceLabels));
            for(int i = 0; i < sourceValues.length; i++) {
                if(sourceValues[i] == mSearchFilters.source) {
                    mSourceSpinner.setSelection(i);
                    break;
                }
            }

            // Mod loader filter (mods only; preselected from the instance in mod mode).
            final String[] loaderValues = {null, "fabric", "forge", "quilt", "neoforge"};
            String[] loaderLabels = {
                    getString(R.string.search_filter_any_loader),
                    getString(R.string.modloader_fabric),
                    getString(R.string.modloader_forge),
                    getString(R.string.modloader_quilt),
                    getString(R.string.modloader_neoforge)};
            mLoaderSpinner.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, loaderLabels));
            for(int i = 0; i < loaderValues.length; i++) {
                String value = loaderValues[i];
                if(value == null ? mSearchFilters.modloader == null
                        : value.equalsIgnoreCase(mSearchFilters.modloader)) {
                    mLoaderSpinner.setSelection(i);
                    break;
                }
            }
            // Content type (mods tab only): mods / resource packs / shaders.
            final String[] typeValues = {SearchFilters.TYPE_MOD, SearchFilters.TYPE_RESOURCEPACK, SearchFilters.TYPE_SHADER};
            String[] typeLabels = {
                    getString(R.string.search_filter_type_mods),
                    getString(R.string.search_filter_type_resourcepacks),
                    getString(R.string.search_filter_type_shaders)};
            mTypeSpinner.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, typeLabels));
            String currentType = mSearchFilters.effectiveProjectType();
            for(int i = 0; i < typeValues.length; i++) {
                if(typeValues[i].equals(currentType)) {
                    mTypeSpinner.setSelection(i);
                    break;
                }
            }

            if(!mModeMod) {
                // Modpacks have no single mod loader to filter by.
                mLoaderSpinner.setVisibility(View.GONE);
                if(mLoaderLabel != null) mLoaderLabel.setVisibility(View.GONE);
                mTypeSpinner.setVisibility(View.GONE);
                if(mTypeLabel != null) mTypeLabel.setVisibility(View.GONE);
            }

            // Apply visually all the current settings
            mSelectedVersion.setText(mSearchFilters.mcVersion);

            // Apply the new settings
            mApplyButton.setOnClickListener(v -> {
                mSearchFilters.mcVersion = mSelectedVersion.getText().toString();
                mSearchFilters.source = sourceValues[mSourceSpinner.getSelectedItemPosition()];
                mSearchFilters.modloader = loaderValues[mLoaderSpinner.getSelectedItemPosition()];
                if(mModeMod) {
                    mSearchFilters.projectType = typeValues[mTypeSpinner.getSelectedItemPosition()];
                    mSearchFilters.isModpack = false;
                }
                searchMods(mSearchEditText.getText().toString());
                dialogInterface.dismiss();
            });
        });


        dialog.show();
    }
}
