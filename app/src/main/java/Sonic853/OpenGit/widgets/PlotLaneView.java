package com.Sonic853.OpenGit.widgets;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.widget.ImageView;
import com.Sonic853.OpenGit.R;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import org.eclipse.jgit.revplot.PlotLane;

@SuppressLint("AppCompatCustomView") // Draws the entire graph on Canvas; there is no image drawable to tint.
public class PlotLaneView extends ImageView {
    private final List<Integer> mChildren = new ArrayList<>();
    private int mLane;
    private final List<Integer> mParent = new ArrayList<>();
    private Set<Integer> mPassing;
    public static int RADIUS = 3;
    private final int[] laneColors = getResources().getIntArray(R.array.commit_graph_colors);
    private static final Paint PAINT = new Paint();

    static {
        PAINT.setStyle(Paint.Style.FILL);
    }

    public PlotLaneView(Context context) {
        super(context);
    }

    public PlotLaneView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public PlotLaneView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Resources r = getResources();
        float radius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, RADIUS, r.getDisplayMetrics());
        PAINT.setStrokeWidth(radius);
        float cx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, (this.mLane + 1) * RADIUS * 2, r.getDisplayMetrics());
        float cy = getHeight() / 2;
        for (Integer childLane : this.mChildren) {
            if (this.mPassing.contains(childLane)) {
                childLane = Integer.valueOf(this.mLane);
            }
            PAINT.setColor(laneColors[childLane.intValue() % laneColors.length]);
            canvas.drawLine(cx, cy, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, (childLane.intValue() + 1) * RADIUS * 2, r.getDisplayMetrics()), 0.0f, PAINT);
        }
        for (Integer parentLane : this.mParent) {
            if (this.mPassing.contains(parentLane)) {
                parentLane = Integer.valueOf(this.mLane);
            }
            PAINT.setColor(laneColors[parentLane.intValue() % laneColors.length]);
            canvas.drawLine(cx, cy, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, (parentLane.intValue() + 1) * RADIUS * 2, r.getDisplayMetrics()), getHeight(), PAINT);
        }
        if (this.mPassing != null) {
            for (Integer childLane2 : this.mPassing) {
                PAINT.setColor(laneColors[childLane2.intValue() % laneColors.length]);
                float chx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, (childLane2.intValue() + 1) * RADIUS * 2, r.getDisplayMetrics());
                canvas.drawLine(chx, 0.0f, chx, getHeight(), PAINT);
            }
        }
        PAINT.setColor(laneColors[this.mLane % laneColors.length]);
        canvas.drawCircle(cx, cy, radius, PAINT);
    }

    public void setLane(int lane) {
        this.mLane = lane;
    }

    public void clearLines() {
        this.mChildren.clear();
        this.mParent.clear();
    }

    public void addChildLane(int position) {
        this.mChildren.add(0, Integer.valueOf(position));
    }

    public void setPassing(ArrayList<PlotLane> passing) {
        if (this.mPassing == null) {
            this.mPassing = new HashSet<>();
        }
        this.mPassing.clear();
        Iterator<PlotLane> it = passing.iterator();
        while (it.hasNext()) {
            PlotLane plotLane = it.next();
            this.mPassing.add(Integer.valueOf(plotLane.getPosition()));
        }
    }

    public void addParentLane(int position) {
        this.mParent.add(0, Integer.valueOf(position));
    }
}
