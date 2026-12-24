package com.theskyc.nreader.adapters;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.components.status.Status;
import com.theskyc.nreader.components.status.StatusColorPickerDialog;
import com.theskyc.nreader.components.status.StatusManager;
import com.theskyc.nreader.components.status.StatusNameInput;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.Utility;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;

public class StatusManagerAdapter extends RecyclerView.Adapter<StatusManagerAdapter.ViewHolder> {
    private final List<Status> statusList;
    private final Activity activity;
    private int newColor;

    public StatusManagerAdapter(Activity activity) {
        statusList = StatusManager.toList();
        this.activity = activity;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int resId = R.layout.entry_status;
        View view = LayoutInflater.from(activity).inflate(resId, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        if (holder.getBindingAdapterPosition() == statusList.size()) {
            holder.name.setText(R.string.add);
            holder.color.setVisibility(View.INVISIBLE);
            holder.cancel.setImageResource(R.drawable.ic_add);
            Global.setTint(activity, holder.cancel.getDrawable());
            holder.cancel.setOnClickListener(null);
            holder.cancel.setClickable(false);
            holder.cancel.setFocusable(false);
            holder.cancel.setContentDescription(null);
            holder.cancel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            holder.master.setOnClickListener(v -> updateStatus(null));
            return;
        }
        Status status = statusList.get(holder.getBindingAdapterPosition());
        holder.name.setText(status.name);
        holder.color.setVisibility(View.VISIBLE);
        holder.color.setBackgroundTintList(ColorStateList.valueOf(status.opaqueColor()));

        holder.cancel.setImageResource(R.drawable.ic_delete);
        Global.setTint(activity, holder.cancel.getDrawable());
        holder.cancel.setFocusable(true);
        holder.cancel.setContentDescription(activity.getString(R.string.status_delete_action, status.name));
        holder.cancel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        holder.master.setOnClickListener(v -> updateStatus(status));
        holder.cancel.setOnClickListener(v -> new MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.status_delete_title)
            .setMessage(activity.getString(R.string.status_delete_message, status.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete, (dialog, which) -> {
                int index = statusList.indexOf(status);
                if (index < 0) return;
                StatusManager.remove(status);
                statusList.remove(index);
                notifyItemRemoved(index);
            })
            .show());
    }

    @Override
    public int getItemCount() {
        return statusList.size() + 1;
    }

    @Override
    public int getItemViewType(int position) {
        return position == statusList.size() ? 1 : 0;
    }

    private void updateStatus(@Nullable Status status) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        LinearLayout layout = (LinearLayout) View.inflate(activity, R.layout.dialog_add_status, null);
        EditText name = layout.findViewById(R.id.name);
        Button btnColor = layout.findViewById(R.id.color);
        View colorSwatch = layout.findViewById(R.id.color_swatch);
        int color;
        if (status == null) {
            do {
                color = Utility.RANDOM.nextInt() | 0xff000000;
            } while (color == Color.BLACK || color == Color.WHITE);
        } else {
            color = status.opaqueColor();
        }
        newColor = color;
        colorSwatch.setBackgroundTintList(ColorStateList.valueOf(color));
        name.setText(status == null ? "" : status.name);
        StatusNameInput.clearErrorOnEdit(layout.findViewById(R.id.name_input));
        btnColor.setOnClickListener(v -> StatusColorPickerDialog.show(activity, newColor, selectedColor -> {
            if (selectedColor == Color.WHITE || selectedColor == Color.BLACK) {
                FeedbackCenter.show(activity, new FeedbackMessage(
                    activity.getString(R.string.invalid_color_selected), FeedbackMessage.Category.WARNING,
                    FeedbackMessage.Priority.ROUTINE, "status-color-invalid", 3000, false, null, null));
                return;
            }
            newColor = selectedColor;
            colorSwatch.setBackgroundTintList(ColorStateList.valueOf(selectedColor));
        }));
        builder.setView(layout);
        builder.setTitle(status == null ? R.string.create_new_status : R.string.update_status);
        builder.setPositiveButton(R.string.ok, null);
        builder.setNegativeButton(R.string.cancel, null);
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!StatusNameInput.validate(layout.findViewById(R.id.name_input), status)) return;
            Status newStatus = StatusManager.updateStatus(status, name.getText().toString(), newColor);
            if (status == null) {
                statusList.add(newStatus);
                statusList.sort((o1, o2) -> o1.name.compareToIgnoreCase(o2.name));
                int index = statusList.indexOf(newStatus);
                notifyItemInserted(index);
            } else {
                int oldIndex = statusList.indexOf(status);
                statusList.set(oldIndex, newStatus);
                statusList.sort((o1, o2) -> o1.name.compareToIgnoreCase(o2.name));
                int newIndex = statusList.indexOf(newStatus);
                notifyItemMoved(oldIndex, newIndex);
                notifyItemChanged(newIndex);
            }
            dialog.dismiss();
        });
    }


    public static class ViewHolder extends RecyclerView.ViewHolder {
        final LinearLayout master;
        final View color;
        final ImageButton cancel;
        final TextView name;

        public ViewHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.name);
            cancel = itemView.findViewById(R.id.cancelButton);
            color = itemView.findViewById(R.id.color);
            master = itemView.findViewById(R.id.master_layout);
        }
    }
}
