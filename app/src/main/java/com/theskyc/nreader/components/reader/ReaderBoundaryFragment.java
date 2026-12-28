package com.theskyc.nreader.components.reader;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.theskyc.nreader.R;
import com.theskyc.nreader.ZoomActivity;

public final class ReaderBoundaryFragment extends Fragment {
    private static final String ARG_END = "end";

    @NonNull
    public static ReaderBoundaryFragment newInstance(@NonNull ReaderBoundary boundary) {
        ReaderBoundaryFragment fragment = new ReaderBoundaryFragment();
        Bundle arguments = new Bundle();
        arguments.putBoolean(ARG_END, boundary == ReaderBoundary.END);
        fragment.setArguments(arguments);
        return fragment;
    }

    @NonNull
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        ZoomActivity activity = (ZoomActivity) requireActivity();
        ReaderBoundaryView view = (ReaderBoundaryView) inflater.inflate(R.layout.reader_boundary, container, false);
        view.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ReaderBoundary boundary = requireArguments().getBoolean(ARG_END) ? ReaderBoundary.END : ReaderBoundary.START;
        view.bind(boundary, activity.readerBackgroundColor(), activity::toggleReaderControls);
        return view;
    }

    public void applyReaderBackground(@ColorInt int background) {
        if (getView() instanceof ReaderBoundaryView) ((ReaderBoundaryView) getView()).applyReaderBackground(background);
    }
}
