package net.osmand.plus.track.cards;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup.LayoutParams;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard;
import net.osmand.plus.track.helpers.GpxDisplayGroup;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.widgets.chips.ChipItem;
import net.osmand.plus.widgets.chips.HorizontalChipsView;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class PointsGroupsCard extends MapBaseCard {

	@Nullable
	private String selectedGroupName;
	@Nullable
	private Consumer<String> groupSelectionListener;
	private final SelectedGpxFile selectedGpxFile;
	private final List<GpxDisplayGroup> displayGroups = new ArrayList<>();

	public PointsGroupsCard(@NonNull MapActivity mapActivity,
	                        @NonNull List<GpxDisplayGroup> groups,
	                        @NonNull SelectedGpxFile selectedGpxFile) {
		super(mapActivity);
		this.selectedGpxFile = selectedGpxFile;
		displayGroups.addAll(groups);
	}

	@Override
	public int getCardLayoutId() {
		return R.layout.track_groups_card;
	}

	public void setGroupSelectionListener(@Nullable Consumer<String> listener) {
		groupSelectionListener = listener;
	}

	public void setSelectedGroupName(@Nullable String groupName) {
		selectedGroupName = groupName;
		if (view != null) {
			HorizontalChipsView chipsView = view.findViewById(R.id.chips_view);
			ChipItem selected = applySelection(chipsView);
			if (selected != null) {
				chipsView.smoothScrollTo(selected);
			}
		}
	}

	@Nullable
	private ChipItem applySelection(@NonNull HorizontalChipsView chipsView) {
		String selectedId = app.getString(R.string.shared_string_all);
		if (selectedGroupName != null) {
			selectedId = Algorithms.isEmpty(selectedGroupName)
					? app.getString(R.string.shared_string_gpx_points)
					: selectedGroupName;
		}
		ChipItem selected = chipsView.getChipById(selectedId);
		chipsView.setSelected(selected);
		chipsView.notifyDataSetChanged();
		return selected;
	}

	public void updateContent(@NonNull List<GpxDisplayGroup> updatedGroups) {
		displayGroups.clear();
		displayGroups.addAll(updatedGroups);
		updateContent();
	}

	@Override
	protected void updateContent() {
		HorizontalChipsView chipsView = view.findViewById(R.id.chips_view);

		ArrayList<ChipItem> items = new ArrayList<>();
		ChipItem categoryAll = new ChipItem(app.getString(R.string.shared_string_all));
		categoryAll.title = categoryAll.id;
		categoryAll.contentDescription = categoryAll.id;
		items.add(categoryAll);

		int iconSizePx = getDimen(R.dimen.poi_icon_size);
		int iconColorId = ColorUtilities.getSecondaryIconColorId(nightMode);
		int smallPadding = getDimen(R.dimen.content_padding_small);

		for (GpxDisplayGroup group : displayGroups) {
			String categoryDisplayName = Algorithms.isEmpty(group.getName())
					? app.getString(R.string.shared_string_gpx_points)
					: group.getName();
			ChipItem item = new ChipItem(categoryDisplayName);
			item.title = categoryDisplayName;
			item.contentDescription = categoryDisplayName;
			item.tag = group;
			item.onAfterViewBoundCallback = (chip, holder) -> {
				GpxDisplayGroup displayGroup = (GpxDisplayGroup) chip.tag;
				if (selectedGpxFile.isGroupHidden(displayGroup.getName())) {
					Drawable image = getColoredIcon(R.drawable.ic_action_hide_16, iconColorId);
					holder.image.setImageDrawable(image);
					holder.image.setVisibility(View.VISIBLE);

					LayoutParams imgLayoutParams = holder.image.getLayoutParams();
					imgLayoutParams.height = iconSizePx;
					imgLayoutParams.width = iconSizePx;

					int top = holder.container.getPaddingTop();
					int bottom = holder.container.getPaddingBottom();
					holder.container.setPadding(smallPadding, top, smallPadding, bottom);
				}
			};
			items.add(item);
		}
		chipsView.setItems(items);

		ChipItem selected = applySelection(chipsView);
		if (selected != null) {
			chipsView.scrollTo(selected);
		}

		chipsView.setOnSelectChipListener(chip -> {
			GpxDisplayGroup group = (GpxDisplayGroup) chip.tag;
			if (groupSelectionListener != null) {
				groupSelectionListener.accept(group != null ? group.getName() : null);
			}
			return false;
		});
	}
}