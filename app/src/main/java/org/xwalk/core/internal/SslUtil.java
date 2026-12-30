package org.xwalk.core.internal;

import android.net.http.SslCertificate;
import android.net.http.SslError;
import android.util.Log;

public class SslUtil {
    private static final String TAG = "SslUtil";
    static final boolean $assertionsDisabled;

    static {
        $assertionsDisabled = !SslUtil.class.desiredAssertionStatus();
    }

    public static SslError sslErrorFromNetErrorCode(int netError, SslCertificate cert, String url) {
        return new SslError(SslError.SSL_INVALID, cert, url);
    }

    public static SslCertificate getCertificateFromDerBytes(byte[] derBytes) {
        if (derBytes == null) {
            return null;
        }
        try {
            java.security.cert.X509Certificate x509Cert = 
                org.chromium.net.X509Util.createCertificateFromBytes(derBytes);
            return new SslCertificate(x509Cert);
        } catch (Exception e) {
            Log.w(TAG, "Could not read certificate: " + e);
        }
        return null;
    }

    public static boolean shouldDenyRequest(int netError) {
        Log.d(TAG, "shouldDenyRequest called with netError: " + netError + " - returning false (allow all)");
        return false;
    }
}
