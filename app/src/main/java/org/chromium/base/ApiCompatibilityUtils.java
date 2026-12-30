package org.chromium.base;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.StrictMode;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.view.Window;
import java.io.IOException;

public class ApiCompatibilityUtils {
    private static final String TAG = "ApiCompatUtil";
    public static final boolean ASSERTIONS_DISABLED = true;
    
    private ApiCompatibilityUtils() {}
    
    public static byte[] getBytesUtf8(String str) {
        return str.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
    
    public static Drawable getDrawable(Resources res, int id) throws Resources.NotFoundException {
        return getDrawableForDensity(res, id, 0);
    }
    
    @SuppressWarnings("deprecation")
    public static Drawable getDrawableForDensity(Resources res, int id, int density) {
        StrictMode.ThreadPolicy oldPolicy = StrictMode.allowThreadDiskReads();
        try {
            if (density == 0) {
                return res.getDrawable(id, null);
            } else {
                return res.getDrawableForDensity(id, density, null);
            }
        } finally {
            StrictMode.setThreadPolicy(oldPolicy);
        }
    }
    
    public static int checkPermission(Context context, String permission, int pid, int uid) {
        try {
            return context.checkPermission(permission, pid, uid);
        } catch (RuntimeException e) {
            return PackageManager.PERMISSION_DENIED;
        }
    }
    
    public static void setTaskDescription(Activity activity, String label, Bitmap icon, int color) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                ActivityManager.TaskDescription description = new ActivityManager.TaskDescription(label, icon, color);
                activity.setTaskDescription(description);
            } catch (Exception e) {
                Log.w(TAG, "setTaskDescription failed: " + e.getMessage());
            }
        }
    }
    
    public static Bitmap getBitmapByUri(ContentResolver cr, Uri uri) throws IOException {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return android.graphics.ImageDecoder.decodeBitmap(
                    android.graphics.ImageDecoder.createSource(cr, uri)
                );
            } else {
                return MediaStore.Images.Media.getBitmap(cr, uri);
            }
        } catch (IOException e) {
            return null;
        }
    }
    
    public static void moveTaskToFront(Context context, int taskId, int flags) {
        moveTaskToFront(context, taskId, flags, null);
    }
    
    @SuppressWarnings("deprecation")
    public static void moveTaskToFront(Context context, int taskId, int flags, Bundle bOptions) {
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            Log.w(TAG, "Context#getSystemService returned null ActivityManager");
            return;
        }
        try {
            if (bOptions == null) {
                am.moveTaskToFront(taskId, flags);
            } else {
                am.moveTaskToFront(taskId, flags, bOptions);
            }
        } catch (NullPointerException e) {
            Log.w(TAG, "Caught expected NPE from Android API", e);
        }
    }
    
    public static void finishAfterTransition(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.finishAfterTransition();
        } else {
            activity.finish();
        }
    }
    
    public static void finishAndRemoveTask(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.finishAndRemoveTask();
        } else {
            activity.finish();
        }
    }
    
    public static int getColor(Resources res, int id, Resources.Theme theme) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return res.getColor(id, theme);
        } else {
            return res.getColor(id);
        }
    }
    
    public static void setStatusBarColor(Activity activity, int color) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            activity.getWindow().setStatusBarColor(color);
        }
    }
    
    public static void setStatusBarColor(Window window, int color) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.setStatusBarColor(color);
        }
    }
    
    public static boolean isLayoutRtl(View view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            return view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        }
        return false;
    }
    
    @SuppressWarnings("deprecation")
    public static Drawable getColorFilter(Drawable drawable) {
        return drawable;
    }
    
    @SuppressWarnings("deprecation")
    public static android.content.res.ColorStateList getColorStateList(Resources res, int id, Resources.Theme theme) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return res.getColorStateList(id, theme);
        } else {
            return res.getColorStateList(id);
        }
    }
    
    @SuppressWarnings("deprecation")
    public static Drawable getUserBadgedDrawableForDensity(PackageManager pm, Drawable drawable, android.os.UserHandle user, android.graphics.Rect badgeLocation, int density) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return pm.getUserBadgedDrawableForDensity(drawable, user, badgeLocation, density);
        }
        return drawable;
    }
    
    @SuppressWarnings("deprecation")
    public static Drawable getUserBadgedIcon(PackageManager pm, Drawable icon, android.os.UserHandle user) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            return pm.getUserBadgedIcon(icon, user);
        }
        return icon;
    }
    
    public static boolean isInteractive(Context context) {
        android.os.PowerManager pm = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
                return pm.isInteractive();
            } else {
                return pm.isScreenOn();
            }
        }
        return false;
    }
    
    public static void setElevation(View view, float elevation) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            view.setElevation(elevation);
        }
    }
    
    @SuppressWarnings("deprecation")
    public static void setTextAppearance(android.widget.TextView textView, int resId) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            textView.setTextAppearance(resId);
        } else {
            textView.setTextAppearance(textView.getContext(), resId);
        }
    }
}
