package net.osmand.plus.measurementtool;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.osmand.plus.R;
import net.osmand.plus.base.MenuBottomSheetDialogFragment;
import net.osmand.plus.base.bottomsheetmenu.BaseBottomSheetItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.LongDescriptionItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.helpers.TrackSelectSegmentAdapter;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.TreeSet;

public class ImportSegmentsBottomSheet extends MenuBottomSheetDialogFragment {

	public static final String TAG = ImportSegmentsBottomSheet.class.getSimpleName();

	private GpxFile gpxFile;
	private boolean importWaypoints;
	private final TreeSet<Integer> selected = new TreeSet<>();
	private ConcatAdapter adapter;

	@Override
	protected boolean useScrollableItemsContainer() {
		return false;
	}

	@Override
	protected boolean useExpandableList() {
		return true;
	}

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		int count = gpxFile.getNonEmptyTrkSegments(false).size();
		int waypointsCount = gpxFile.getPointsList().size();

		items.add(new TitleItem(Algorithms.getFileWithoutDirs(gpxFile.getPath())));
		items.add(new LongDescriptionItem(getString(R.string.plan_route_import_segments_descr)));

		TrackSelectSegmentAdapter segmentsAdapter = new TrackSelectSegmentAdapter(requireContext(), gpxFile);
		segmentsAdapter.setSelectedIndexes(selected);
		segmentsAdapter.setAdapterListener(item -> {
			if (!selected.remove(item.index)) {
				selected.add(item.index);
			}
			updateSelection();
		});
		CheckRowAdapter selectAll = new CheckRowAdapter() {
			@Override
			void bind(@NonNull TextView title, @NonNull CompoundButton checkBox) {
				boolean all = selected.size() == count;
				title.setText(all ? R.string.shared_string_deselect_all : R.string.shared_string_select_all);
				checkBox.setChecked(all);
			}

			@Override
			void onClick() {
				boolean all = selected.size() == count;
				selected.clear();
				for (int i = 0; !all && i < count; i++) {
					selected.add(i);
				}
				updateSelection();
			}
		};
		adapter = new ConcatAdapter(selectAll, segmentsAdapter);
		if (waypointsCount > 0) {
			adapter.addAdapter(new CheckRowAdapter() {
				@Override
				void bind(@NonNull TextView title, @NonNull CompoundButton checkBox) {
					title.setText(getString(R.string.ltr_or_rtl_combine_with_brackets,
							getString(R.string.shared_string_waypoints), String.valueOf(waypointsCount)));
					checkBox.setChecked(importWaypoints);
				}

				@Override
				void onClick() {
					importWaypoints = !importWaypoints;
					updateSelection();
				}
			});
		}
		RecyclerView recyclerView = (RecyclerView) inflate(R.layout.bottom_sheet_select_segment);
		recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));
		recyclerView.setItemAnimator(null);
		recyclerView.setAdapter(adapter);
		items.add(new BaseBottomSheetItem.Builder().setCustomView(recyclerView).create());
	}

	private void updateSelection() {
		adapter.notifyDataSetChanged();
		updateBottomButtons();
	}

	@Override
	protected void updateBottomButtons() {
		super.updateBottomButtons();
		if (rightButton != null) {
			String add = getString(R.string.shared_string_add);
			rightButton.setTitle(selected.isEmpty() ? add
					: getString(R.string.ltr_or_rtl_combine_with_brackets, add, String.valueOf(selected.size())));
		}
	}

	@Override
	protected boolean isRightBottomButtonEnabled() {
		return !selected.isEmpty();
	}

	@Override
	protected int getDismissButtonTextId() {
		return R.string.shared_string_cancel;
	}

	@Override
	protected int getRightBottomButtonTextId() {
		return R.string.shared_string_add;
	}

	@Override
	protected void onRightBottomButtonClick() {
		if (getTargetFragment() instanceof MeasurementToolFragment fragment) {
			fragment.importSegments(gpxFile, new ArrayList<>(selected), importWaypoints);
		}
		dismiss();
	}

	private abstract class CheckRowAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

		abstract void bind(@NonNull TextView title, @NonNull CompoundButton checkBox);

		abstract void onClick();

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			View view = inflate(R.layout.gpx_segment_list_item, parent, false);
			view.findViewById(R.id.read_section).setVisibility(View.GONE);
			view.findViewById(R.id.icon).setVisibility(View.INVISIBLE);
			CompoundButton checkBox = view.findViewById(R.id.check_box);
			checkBox.setVisibility(View.VISIBLE);
			UiUtilities.setupCompoundButton(nightMode, ColorUtilities.getActiveColor(requireContext(), nightMode), checkBox);
			view.setOnClickListener(v -> onClick());
			return new RecyclerView.ViewHolder(view) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
			bind(holder.itemView.findViewById(R.id.name), holder.itemView.findViewById(R.id.check_box));
		}

		@Override
		public int getItemCount() {
			return 1;
		}
	}

	public static void showInstance(@NonNull FragmentManager manager, @NonNull MeasurementToolFragment target,
	                                @NonNull GpxFile gpxFile) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			ImportSegmentsBottomSheet fragment = new ImportSegmentsBottomSheet();
			fragment.gpxFile = gpxFile;
			for (int i = 0; i < gpxFile.getNonEmptyTrkSegments(false).size(); i++) {
				fragment.selected.add(i);
			}
			fragment.importWaypoints = !gpxFile.getPointsList().isEmpty();
			fragment.setRetainInstance(true);
			fragment.setTargetFragment(target, 0);
			fragment.show(manager, TAG);
		}
	}
}
