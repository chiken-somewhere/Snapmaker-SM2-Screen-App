package com.snapmaker.fabscreen.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import fabscreen.libraries.legacy.data.machine.TemperatureHistory;
import fabscreen.libraries.legacy.lib.DimensUtils;

/**
 * Temperatures of the last ten minutes, targets as dashed lines.
 */
public class TemperatureGraphView extends View {
    public static final int[] COLORS = {Color.parseColor("#F5853D"), Color.parseColor("#40CBFF"), Color.parseColor("#F85A98"),
            Color.parseColor("#7ED957"), Color.parseColor("#B388FF")};
    private static final int GRID_COLOR = Color.parseColor("#434242");
    private static final int TEXT_COLOR = Color.parseColor("#9B9B9B");
    private static final int STEP_DEGREES = 50;
    private static final int STEP_MINUTES = 2;
    private static final int MIN_TOP_DEGREES = 100;

    private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTargetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGridPaint = new Paint();
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mLine = new Path();
    private final Path mTarget = new Path();
    private final int[] mMax = new int[1];

    public TemperatureGraphView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        mLinePaint.setStyle(Paint.Style.STROKE);
        mLinePaint.setStrokeWidth(dp(2));
        mTargetPaint.setStyle(Paint.Style.STROKE);
        mTargetPaint.setStrokeWidth(dp(1));
        mTargetPaint.setPathEffect(new DashPathEffect(new float[]{dp(4), dp(4)}, 0));
        mGridPaint.setColor(GRID_COLOR);
        mTextPaint.setColor(TEXT_COLOR);
        mTextPaint.setTextSize(dp(11));
        // Dashed paths are not drawn by the hardware layer on all devices.
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    private int dp(int value) {
        return DimensUtils.dp2px(value, getContext());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final TemperatureHistory history = TemperatureHistory.getInstance();
        final long now = System.currentTimeMillis();

        mMax[0] = MIN_TOP_DEGREES;
        for (int channel = 0; channel < TemperatureHistory.CHANNELS; channel++) {
            if (!history.hasChannel(channel)) continue;
            history.read(channel, (time, value, target) -> mMax[0] = Math.max(mMax[0], Math.max(value, target)));
        }
        final int top = (mMax[0] / STEP_DEGREES + 1) * STEP_DEGREES;

        final float left = dp(30);
        final float right = getWidth() - dp(8);
        final float upper = dp(8);
        final float lower = getHeight() - dp(20);
        final float perDegree = (lower - upper) / top;
        final float perMs = (right - left) / TemperatureHistory.DURATION_MS;

        mTextPaint.setTextAlign(Paint.Align.RIGHT);
        for (int degrees = 0; degrees <= top; degrees += STEP_DEGREES) {
            final float y = lower - degrees * perDegree;
            canvas.drawLine(left, y, right, y, mGridPaint);
            canvas.drawText(String.valueOf(degrees), left - dp(4), y + dp(4), mTextPaint);
        }
        mTextPaint.setTextAlign(Paint.Align.CENTER);
        for (int minutes = 0; minutes * 60000L < TemperatureHistory.DURATION_MS; minutes += STEP_MINUTES) {
            final float x = right - minutes * 60000L * perMs;
            canvas.drawLine(x, upper, x, lower, mGridPaint);
            canvas.drawText(minutes == 0 ? "0" : "-" + minutes + " min", Math.min(x, right - dp(4)), getHeight() - dp(6), mTextPaint);
        }

        for (int channel = TemperatureHistory.CHANNELS - 1; channel >= 0; channel--) {
            if (!history.hasChannel(channel)) continue;
            mLine.reset();
            mTarget.reset();
            history.read(channel, (time, value, target) -> {
                final float x = right - (now - time) * perMs;
                if (x < left || x > right + 1) return;
                addPoint(mLine, x, lower - value * perDegree);
                addPoint(mTarget, x, lower - target * perDegree);
            });
            mTargetPaint.setColor(COLORS[channel]);
            mLinePaint.setColor(COLORS[channel]);
            canvas.drawPath(mTarget, mTargetPaint);
            canvas.drawPath(mLine, mLinePaint);
        }
    }

    private static void addPoint(Path path, float x, float y) {
        if (path.isEmpty()) {
            path.moveTo(x, y);
        } else {
            path.lineTo(x, y);
        }
    }
}
