package com.theskyc.nreader.components.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import com.theskyc.nreader.R;

public final class GalleryDetailHeading extends FrameLayout {
    private View cover;
    private View flag;
    private View id;
    private GalleryTitleView title;
    private boolean stackedMetadata;
    private int metadataTop;
    private int titleStart;
    private int titleTop;

    public GalleryDetailHeading(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        cover = findViewById(R.id.gallery_cover);
        flag = findViewById(R.id.gallery_shell_language);
        id = findViewById(R.id.id_num);
        title = findViewById(R.id.gallery_title);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        LayoutParams coverParams = params(cover);
        int coverWidth = Math.min(width, coverParams.width);
        int coverHeight = coverParams.height;
        cover.measure(exactly(coverWidth), exactly(coverHeight));

        int coverLimit = MeasureSpec.makeMeasureSpec(coverWidth, MeasureSpec.AT_MOST);
        measureMetadata(flag, coverLimit);
        measureMetadata(id, coverLimit);
        int flagWidth = visibleWidth(flag);
        int idWidth = visibleWidth(id);
        stackedMetadata = flagWidth > 0 && idWidth > 0
            && flagWidth + params(flag).getMarginEnd() + idWidth > coverWidth;
        int flagHeight = visibleHeight(flag);
        int idHeight = visibleHeight(id);
        metadataTop = coverHeight + Math.max(flagHeight == 0 ? 0 : params(flag).topMargin,
            idHeight == 0 ? 0 : params(id).topMargin);
        int coverBlockHeight = metadataTop
            + (stackedMetadata ? flagHeight + idHeight : Math.max(flagHeight, idHeight));

        int gap = params(title).getMarginStart();
        int inset = coverWidth + gap;
        boolean besideCover = width - inset >= 3 * title.getTextSize();
        titleStart = besideCover && !title.isExpanded() ? inset : 0;
        titleTop = besideCover ? 0 : coverBlockHeight + gap;
        title.setCoverExclusion(besideCover ? inset : 0, coverBlockHeight);
        int titleHeightSpec = title.isExpanded() ? MeasureSpec.UNSPECIFIED
            : MeasureSpec.makeMeasureSpec(coverBlockHeight, MeasureSpec.AT_MOST);
        title.measure(exactly(width - titleStart), titleHeightSpec);
        setMeasuredDimension(width, Math.max(coverBlockHeight, titleTop + title.getMeasuredHeight()));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int coverWidth = cover.getMeasuredWidth();
        int flagHeight = visibleHeight(flag);
        int idHeight = visibleHeight(id);
        int rowHeight = Math.max(flagHeight, idHeight);
        place(cover, 0, 0);
        if (flagHeight > 0) place(flag, 0, metadataTop + (stackedMetadata ? 0 : (rowHeight - flagHeight) / 2));
        if (idHeight > 0) {
            int idTop = metadataTop + (stackedMetadata ? flagHeight : (rowHeight - idHeight) / 2);
            place(id, coverWidth - id.getMeasuredWidth(), idTop);
        }
        place(title, titleStart, titleTop);
    }

    private void place(View view, int start, int top) {
        int width = view.getMeasuredWidth();
        int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - start - width : start;
        view.layout(left, top, left + width, top + view.getMeasuredHeight());
    }

    private static void measureMetadata(View view, int widthSpec) {
        if (view.getVisibility() == GONE) return;
        LayoutParams params = params(view);
        view.measure(getChildMeasureSpec(widthSpec, 0, params.width),
            getChildMeasureSpec(MeasureSpec.UNSPECIFIED, 0, params.height));
    }

    private static int visibleWidth(View view) {
        return view.getVisibility() == GONE ? 0 : view.getMeasuredWidth();
    }

    private static int visibleHeight(View view) {
        return view.getVisibility() == GONE ? 0 : view.getMeasuredHeight();
    }

    private static LayoutParams params(View view) {
        return (LayoutParams) view.getLayoutParams();
    }

    private static int exactly(int size) {
        return MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY);
    }
}
