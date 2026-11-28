package com.Sonic853.OpenGit.widgets;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import com.Sonic853.OpenGit.R;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

@SuppressLint({"DrawAllocation"})
public class FlowLayout extends ViewGroup {
    public static final int DEFAULT_HORIZONTAL_SPACING = 5;
    public static final int DEFAULT_VERTICAL_SPACING = 5;
    private List<RowMeasurement> currentRows;
    private final int horizontalSpacing;
    private final int verticalSpacing;

    public FlowLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.currentRows = Collections.emptyList();
        TypedArray styledAttributes = context.obtainStyledAttributes(attrs, R.styleable.FlowLayout);
        this.horizontalSpacing = styledAttributes.getDimensionPixelSize(R.styleable.FlowLayout_android_horizontalSpacing, DEFAULT_HORIZONTAL_SPACING);
        this.verticalSpacing = styledAttributes.getDimensionPixelSize(R.styleable.FlowLayout_android_verticalSpacing, DEFAULT_VERTICAL_SPACING);
        styledAttributes.recycle();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = View.MeasureSpec.getMode(widthMeasureSpec);
        int heightMode = View.MeasureSpec.getMode(heightMeasureSpec);
        int maxInternalWidth = View.MeasureSpec.getSize(widthMeasureSpec) - getHorizontalPadding();
        int maxInternalHeight = View.MeasureSpec.getSize(heightMeasureSpec) - getVerticalPadding();
        List<RowMeasurement> rows = new ArrayList<>();
        RowMeasurement currentRow = new RowMeasurement(maxInternalWidth, widthMode);
        rows.add(currentRow);
        for (View child : getLayoutChildren()) {
            ViewGroup.LayoutParams childLayoutParams = child.getLayoutParams();
            int childWidthSpec = createChildMeasureSpec(childLayoutParams.width, maxInternalWidth, widthMode);
            int childHeightSpec = createChildMeasureSpec(childLayoutParams.height, maxInternalHeight, heightMode);
            child.measure(childWidthSpec, childHeightSpec);
            int childWidth = child.getMeasuredWidth();
            int childHeight = child.getMeasuredHeight();
            if (currentRow.wouldExceedMax(childWidth)) {
                currentRow = new RowMeasurement(maxInternalWidth, widthMode);
                rows.add(currentRow);
            }
            currentRow.addChildDimensions(childWidth, childHeight);
        }
        int longestRowWidth = 0;
        int totalRowHeight = 0;
        for (int index = 0; index < rows.size(); index++) {
            RowMeasurement row = rows.get(index);
            totalRowHeight += row.getHeight();
            if (index < rows.size() - 1) {
                totalRowHeight += this.verticalSpacing;
            }
            longestRowWidth = Math.max(longestRowWidth, row.getWidth());
        }
        setMeasuredDimension(widthMode == 1073741824 ? View.MeasureSpec.getSize(widthMeasureSpec) : getHorizontalPadding() + longestRowWidth, heightMode == 1073741824 ? View.MeasureSpec.getSize(heightMeasureSpec) : getVerticalPadding() + totalRowHeight);
        this.currentRows = Collections.unmodifiableList(rows);
    }

    private int createChildMeasureSpec(int childLayoutParam, int max, int parentMode) {
        if (childLayoutParam == ViewGroup.LayoutParams.MATCH_PARENT) {
            return View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.EXACTLY);
        }
        if (childLayoutParam == ViewGroup.LayoutParams.WRAP_CONTENT) {
            int mode = parentMode == View.MeasureSpec.UNSPECIFIED ? View.MeasureSpec.UNSPECIFIED : View.MeasureSpec.AT_MOST;
            return View.MeasureSpec.makeMeasureSpec(max, mode);
        }
        return View.MeasureSpec.makeMeasureSpec(childLayoutParam, View.MeasureSpec.EXACTLY);
    }

    @Override
    protected void onLayout(boolean changed, int leftPosition, int topPosition, int rightPosition, int bottomPosition) {
        int widthOffset = getMeasuredWidth() - getPaddingRight();
        int x = getPaddingLeft();
        int y = getPaddingTop();
        Iterator<RowMeasurement> rowIterator = this.currentRows.iterator();
        RowMeasurement currentRow = rowIterator.next();
        for (View child : getLayoutChildren()) {
            int childWidth = child.getMeasuredWidth();
            int childHeight = child.getMeasuredHeight();
            if (x + childWidth > widthOffset) {
                x = getPaddingLeft();
                y += currentRow.height + this.verticalSpacing;
                if (rowIterator.hasNext()) {
                    RowMeasurement currentRow2 = rowIterator.next();
                    currentRow = currentRow2;
                }
            }
            child.layout(x, y, x + childWidth, y + childHeight);
            x += this.horizontalSpacing + childWidth;
        }
    }

    private List<View> getLayoutChildren() {
        List<View> children = new ArrayList<>();
        for (int index = 0; index < getChildCount(); index++) {
            View child = getChildAt(index);
            if (child.getVisibility() != View.GONE) {
                children.add(child);
            }
        }
        return children;
    }

    protected int getVerticalPadding() {
        return getPaddingTop() + getPaddingBottom();
    }

    protected int getHorizontalPadding() {
        return getPaddingLeft() + getPaddingRight();
    }

    private final class RowMeasurement {
        private int height;
        private final int maxWidth;
        private int width;
        private final int widthMode;

        public RowMeasurement(int maxWidth, int widthMode) {
            this.maxWidth = maxWidth;
            this.widthMode = widthMode;
        }

        public int getHeight() {
            return this.height;
        }

        public int getWidth() {
            return this.width;
        }

        public boolean wouldExceedMax(int childWidth) {
            return this.widthMode != 0 && getNewWidth(childWidth) > this.maxWidth;
        }

        public void addChildDimensions(int childWidth, int childHeight) {
            this.width = getNewWidth(childWidth);
            this.height = Math.max(this.height, childHeight);
        }

        private int getNewWidth(int childWidth) {
            return this.width == 0 ? childWidth : childWidth + this.width + FlowLayout.this.horizontalSpacing;
        }
    }
}
