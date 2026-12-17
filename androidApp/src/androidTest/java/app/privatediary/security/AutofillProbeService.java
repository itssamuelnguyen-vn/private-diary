package app.privatediary.security;

import android.app.assist.AssistStructure;
import android.os.CancellationSignal;
import android.service.autofill.AutofillService;
import android.service.autofill.FillCallback;
import android.service.autofill.FillContext;
import android.service.autofill.FillRequest;
import android.service.autofill.SaveCallback;
import android.service.autofill.SaveRequest;
import android.util.Log;
import android.view.autofill.AutofillValue;
import java.util.List;

/**
 * An autofill service of "another app", for AutofillExposureInstrumentedTest: it offers nothing and logs only how many
 * fields it was given and how many of them carried a value or a text. Never a value, a text, a hint or a length.
 * In Java on purpose: it runs in the process of the test APK, which does not contain the Kotlin library.
 */
public final class AutofillProbeService extends AutofillService {
    static final String TAG = "AutofillProbe";

    private static final class Counts {
        int nodes;
        int values;
        int texts;
        int passwords;
    }

    @Override
    public void onFillRequest(FillRequest request, CancellationSignal cancellation, FillCallback callback) {
        log("fill manual=" + ((request.getFlags() & FillRequest.FLAG_MANUAL_REQUEST) != 0), request.getFillContexts());
        callback.onSuccess(null);
    }

    @Override
    public void onSaveRequest(SaveRequest request, SaveCallback callback) {
        log("save manual=false", request.getFillContexts());
        callback.onSuccess();
    }

    private static void log(String kind, List<FillContext> contexts) {
        Counts counts = new Counts();
        for (FillContext context : contexts) {
            AssistStructure structure = context.getStructure();
            for (int i = 0; i < structure.getWindowNodeCount(); i++) {
                count(structure.getWindowNodeAt(i).getRootViewNode(), counts);
            }
        }
        Log.i(TAG, kind + " nodes=" + counts.nodes + " passwords=" + counts.passwords
            + " values=" + counts.values + " texts=" + counts.texts);
    }

    private static void count(AssistStructure.ViewNode node, Counts counts) {
        counts.nodes++;
        AutofillValue value = node.getAutofillValue();
        if (value != null && value.isText() && value.getTextValue().length() > 0) counts.values++;
        if (node.getText() != null && node.getText().length() > 0) counts.texts++;
        if (isPassword(node)) counts.passwords++;
        for (int i = 0; i < node.getChildCount(); i++) count(node.getChildAt(i), counts);
    }

    private static boolean isPassword(AssistStructure.ViewNode node) {
        String[] hints = node.getAutofillHints();
        if (hints == null) return false;
        for (String hint : hints) {
            if ("password".equals(hint)) return true;
        }
        return false;
    }
}
