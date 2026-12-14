package org.jimm.android;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import android.Manifest;
import androidx.appcompat.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import org.jimm.android.net.IcqGateway;
import org.jimm.android.net.PendingFileOffer;

public class ReceiveFileActivity extends AppCompatActivity {
    private final androidx.activity.result.ActivityResultLauncher<String> permission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::complete);

    public static boolean canSave(Context context) {
        return FilePreferences.folder(context) != null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                || context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    public static Intent intent(Context context, String offerId) {
        return new Intent(context, ReceiveFileActivity.class).putExtra(FileOfferReceiver.EXTRA_OFFER_ID, offerId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (canSave(this)) complete(true);
        else if (state == null) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);
    }

    static void showOffer(AppCompatActivity activity, PendingFileOffer offer) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.transfer_offer_from, offer.getFromUin()))
                .setMessage(activity.getString(R.string.transfer_file_size, offer.getFileName(), offer.getTotalSize()))
                .setPositiveButton(R.string.transfer_accept, (dialog, which) -> activity.startActivity(intent(activity, offer.getId())))
                .setNegativeButton(R.string.transfer_reject, (dialog, which) -> IcqGateway.rejectFileOffer(offer.getId()))
                .setOnCancelListener(dialog -> IcqGateway.rejectFileOffer(offer.getId()))
                .show();
    }

    private PendingFileOffer offer;
    @SuppressWarnings("deprecation")
    private ProgressDialog progress;

    @SuppressWarnings("deprecation")
    private void complete(boolean granted) {
        String id = getIntent().getStringExtra(FileOfferReceiver.EXTRA_OFFER_ID);
        if (!granted) {
            if (id != null) IcqGateway.rejectFileOffer(id);
            Toast.makeText(this, R.string.transfer_permission, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        IcqGateway gateway = IcqGateway.get(this);
        offer = gateway.fileOffer(id);
        if (offer == null) {
            Toast.makeText(this, R.string.transfer_expired, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        FilePreferences.confirmMetered(this, offer.getTotalSize(), () -> receive(gateway), this::finish);
    }

    @SuppressWarnings("deprecation")
    private void receive(IcqGateway gateway) {
        progress = new ProgressDialog(this);
        progress.setTitle(R.string.transfer_receiving);
        progress.setMessage(offer.getFileName());
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setCancelable(false);
        progress.setButton(AlertDialog.BUTTON_NEGATIVE, getString(android.R.string.cancel), (dialog, which) -> offer.cancel());
        progress.show();
        offer.setProgressListener((received, total) -> runOnUiThread(() -> {
            if (progress.isShowing()) progress.setProgress(total == 0 ? 100 : (int) (received * 100L / total));
        }));
        offer.setCompletionListener(() -> runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            progress.dismiss();
            Toast.makeText(this, UiErrors.describe(this, offer.getResult()), Toast.LENGTH_LONG).show();
            finish();
        }));
        gateway.startReceiving(offer);
    }

    @Override protected void onDestroy() {
        if (offer != null) {
            offer.setProgressListener(null);
            offer.setCompletionListener(null);
        }
        if (progress != null && progress.isShowing()) progress.dismiss();
        super.onDestroy();
    }
}
