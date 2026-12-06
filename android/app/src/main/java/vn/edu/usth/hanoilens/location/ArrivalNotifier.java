package vn.edu.usth.hanoilens.location;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import vn.edu.usth.hanoilens.MainActivity;
import vn.edu.usth.hanoilens.R;

/** "Đã mở khóa {di sản}" notification for an unlock that happened while the app was not on screen. */
public final class ArrivalNotifier {

    private static final String CHANNEL_ID = "arrival_unlock";
    private static final int NOTIFICATION_ID = 4101;

    private ArrivalNotifier() {
    }

    public static void createChannel(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                context.getString(R.string.arrival_channel_name), NotificationManager.IMPORTANCE_DEFAULT);
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    /** Posts nothing when the app is on screen (P17 opens directly) or the notification permission is missing. */
    @SuppressLint("MissingPermission")
    public static void notifyUnlocked(@NonNull Context context, @NonNull UnlockResult result) {
        if (AppForegroundTracker.isForeground()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtras(result.toBundle());
        PendingIntent contentIntent = PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_nav_explore)
                .setContentTitle(context.getString(R.string.arrival_notification_title, result.getDestinationName()))
                .setContentText(context.getString(R.string.arrival_notification_text))
                .setAutoCancel(true)
                .setContentIntent(contentIntent);
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build());
    }
}
