package fabscreen.libraries.legacy.base;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.MotionEvent;

import fabscreen.libraries.legacy.R;
import fabscreen.libraries.legacy.lib.DimensUtils;
import fabscreen.libraries.legacy.lib.LogHelper;

/**
 * Opens the Android status bar, which is hidden by the full screen app, by swiping down from the top edge.
 */
class StatusBarGesture {
    private static final int EDGE_DP = 32;
    private static final int DISTANCE_DP = 80;
    private static final int NOTIFICATION_ID = 7120;

    private final Activity mActivity;
    private float mStartX;
    private float mStartY;
    private boolean mIsTracking = false;

    StatusBarGesture(Activity activity) {
        mActivity = activity;
    }

    /** @return true if the swipe is complete, the views must not handle this touch any more */
    boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mStartX = event.getX();
                mStartY = event.getY();
                mIsTracking = mStartY <= DimensUtils.dp2px(EDGE_DP, mActivity);
                return false;
            case MotionEvent.ACTION_MOVE:
                final float distance = event.getY() - mStartY;
                if (!mIsTracking || distance < DimensUtils.dp2px(DISTANCE_DP, mActivity)
                        || distance < Math.abs(event.getX() - mStartX)) {
                    return false;
                }
                mIsTracking = false;
                open();
                return true;
            default:
                mIsTracking = false;
                return false;
        }
    }

    private void open() {
        showWayBack();
        try {
            // There is no public API for this.
            @SuppressLint("WrongConstant") final Object statusBar = mActivity.getSystemService("statusbar");
            Class.forName("android.app.StatusBarManager").getMethod("expandSettingsPanel").invoke(statusBar);
        } catch (Exception e) {
            LogHelper.log(e);
            mActivity.startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    /** The screen has no home button, this notification leads back to the same page. */
    private void showWayBack() {
        final Intent intent = new Intent(mActivity, mActivity.getClass())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        final Notification notification = new Notification.Builder(mActivity)
                .setSmallIcon(android.R.drawable.ic_menu_revert)
                .setContentTitle(mActivity.getString(R.string.app_name))
                .setContentText(mActivity.getString(R.string.all_return))
                .setContentIntent(PendingIntent.getActivity(mActivity, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT))
                .setOngoing(true)
                .build();
        getNotificationManager().notify(NOTIFICATION_ID, notification);
    }

    void removeWayBack() {
        getNotificationManager().cancel(NOTIFICATION_ID);
    }

    private NotificationManager getNotificationManager() {
        return (NotificationManager) mActivity.getSystemService(Context.NOTIFICATION_SERVICE);
    }
}
