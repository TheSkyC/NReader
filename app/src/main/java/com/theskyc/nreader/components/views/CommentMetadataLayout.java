package com.theskyc.nreader.components.views;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.theskyc.nreader.R;

public final class CommentMetadataLayout extends LinearLayout {
    private TextView author;
    private TextView date;
    private int dateGap;

    public CommentMetadataLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        author = findViewById(R.id.comment_header);
        date = findViewById(R.id.comment_date);
        dateGap = ((LayoutParams) date.getLayoutParams()).getMarginStart();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int availableWidth = MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
        boolean stacked = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
            && desiredWidth(author) + dateGap + desiredWidth(date) > availableWidth;
        int orientation = stacked ? VERTICAL : HORIZONTAL;
        if (orientation != getOrientation()) {
            setOrientation(orientation);
            LayoutParams authorParams = (LayoutParams) author.getLayoutParams();
            authorParams.width = stacked ? LayoutParams.MATCH_PARENT : 0;
            authorParams.weight = stacked ? 0 : 1;
            author.setLayoutParams(authorParams);
            LayoutParams dateParams = (LayoutParams) date.getLayoutParams();
            dateParams.setMarginStart(stacked ? 0 : dateGap);
            date.setLayoutParams(dateParams);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static int desiredWidth(TextView view) {
        return (int) Math.ceil(Layout.getDesiredWidth(view.getText(), view.getPaint()))
            + view.getCompoundPaddingLeft() + view.getCompoundPaddingRight();
    }
}
