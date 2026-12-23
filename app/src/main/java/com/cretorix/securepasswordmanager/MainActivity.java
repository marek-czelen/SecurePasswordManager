package com.cretorix.securepasswordmanager;

import android.Manifest;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.SpannableString;
import android.util.Log;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.cretorix.securepasswordmanager.crypto.RecoveryQrPayload;
import com.cretorix.securepasswordmanager.crypto.PassphraseQrPayload;
import com.cretorix.securepasswordmanager.crypto.Crypto;
import com.cretorix.securepasswordmanager.crypto.AdvancedImportExport;
import com.cretorix.securepasswordmanager.crypto.PendingVaultAsset;
import com.cretorix.securepasswordmanager.crypto.PasswordHealth;
import com.cretorix.securepasswordmanager.crypto.Totp;
import com.cretorix.securepasswordmanager.crypto.VaultData;
import com.cretorix.securepasswordmanager.crypto.VaultImageProcessor;
import com.cretorix.securepasswordmanager.crypto.VaultItem;
import com.cretorix.securepasswordmanager.crypto.VaultObjectIds;
import com.cretorix.securepasswordmanager.crypto.VaultObjectRef;
import com.cretorix.securepasswordmanager.crypto.VaultSizeLimitException;
import com.cretorix.securepasswordmanager.crypto.VaultTextDataCodec;
import com.cretorix.securepasswordmanager.crypto.VaultV3Format;
import com.cretorix.securepasswordmanager.repository.VaultV3Repository;
import com.cretorix.securepasswordmanager.security.PinPolicy;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.slider.Slider;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputEditText;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import com.journeyapps.barcodescanner.BarcodeEncoder;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;

public final class MainActivity extends AppCompatActivity {
    static final String EXTRA_AUTOFILL_CREATE_TOKEN =
            "com.cretorix.securepasswordmanager.autofill.CREATE_TOKEN";
    private static final String IMAGE_LOG = "SPM_IMAGE_FLOW";
    private static final String RECOVERY_LOG = "SPM_RECOVERY";
    private static final int REQUEST_VAULT_FILE = 4101;
    private static final int MAX_FILE_ATTACHMENT_BYTES = 10 * 1024 * 1024;
    private static final int MAX_DOCUMENT_BYTES = 60 * 1024 * 1024;
    private static final long CLIPBOARD_TIMEOUT_MS = 30_000L;
    private static final String KEY_PENDING_PHOTO = "pending_photo";
    private static final String KEY_PENDING_AUTOFILL_TITLE = "pending_autofill_title";
    private static final String KEY_PENDING_AUTOFILL_URL = "pending_autofill_url";
    private static final String KEY_PENDING_AUTOFILL_PACKAGE = "pending_autofill_package";
    private static final String KEY_AWAITING = "awaiting_result";
    private static final int CATEGORY_PASSWORDS = 0;
    private static final int CATEGORY_FILES_IMAGES = 1;
    private static final int CATEGORY_DOCUMENTS = 2;
    private static final int CATEGORY_EMERGENCY_PASSWORDS = 3;
    private static boolean sImageFlowActive;
    // Survives Activity recreation so background time is measured across the OCR/camera flow.
    private static long sBackgroundedElapsed;

    private VaultV3Repository repository;
    private char[] sessionTruePin;
    private byte[] sessionDek;
    private boolean deviceAuthenticatedSession;
    private boolean sessionRecoveredPrevious;
    private boolean saveInProgress;
    private boolean importSavePending;
    private boolean remoteSyncStarted;
    private boolean remoteSyncInProgress;
    private boolean unlocked;
    private VaultData currentData = VaultData.empty();
    private String pendingAutofillTitle;
    private String pendingAutofillUrl;
    private String pendingAutofillPackage;

    private PasswordAdapter adapter;
    private String searchQuery = "";
    private boolean favoritesOnly;
    private int selectedCategory = CATEGORY_PASSWORDS;
    private androidx.appcompat.app.AlertDialog progressDialog;

    private TextInputEditText recoveryPayloadField;
    private TextInputEditText recoveryPinField;
    private TextView recoveryFileStatus;
    private Uri selectedRecoveryVaultUri;
    private VaultItem pendingFileExport;
    private File pendingPreviewFile;
    private boolean pendingPreviewRecoveredPrevious;
    private boolean scanningPassphraseQr;

    private final Handler clipboardHandler = new Handler(Looper.getMainLooper());
    private final Handler inactivityHandler = new Handler(Looper.getMainLooper());
    private final Runnable lockRunnable = () -> {
        if (unlocked && !remoteSyncInProgress) {
            lock();
        }
    };
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private Uri pendingPhotoUri;
    private Uri pendingContainerPhotoUri;
    // True while an intentional in-app flow (camera, gallery, SAF picker, OCR review,
    // biometric prompt) is foreground, so onStop does not auto-lock during those flows.
    private boolean awaitingResult;

    private final ActivityResultLauncher<String> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                awaitingResult = false;
                if (uri != null) {
                    launchOcrReview(uri);
                }
            });

    private final ActivityResultLauncher<Intent> documentScanLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                awaitingResult = false;
                sImageFlowActive = false;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                   ArrayList<Uri> pages = result.getData().getParcelableArrayListExtra(
                           DocumentScanActivity.EXTRA_PAGE_URIS);
                   String title = result.getData().getStringExtra(
                           DocumentScanActivity.EXTRA_TITLE);
                   if (pages != null && !pages.isEmpty() && title != null
                           && !title.trim().isEmpty()) {
                       addScannedDocument(pages, title);
                   } else {
                       if (pages != null) {
                           deleteTemporaryDocumentPages(pages);
                       }
                       toast(R.string.err_image);
                   }
                }
            });

    private final ActivityResultLauncher<Uri> takePhotoLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                awaitingResult = false;
                if (Boolean.TRUE.equals(success) && pendingPhotoUri != null) {
                    launchOcrReview(pendingPhotoUri);
                }
            });

    private final ActivityResultLauncher<String> cameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (Boolean.TRUE.equals(granted)) {
                    launchContainerCamera();
                } else {
                    awaitingResult = false;
                    sImageFlowActive = false;
                    toast(R.string.err_camera_permission);
                }
            });

    private final ActivityResultLauncher<String> containerCameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (Boolean.TRUE.equals(granted)) {
                    launchContainerCamera();
                } else {
                    awaitingResult = false;
                    sImageFlowActive = false;
                    toast(R.string.err_camera_permission);
                }
            });

    private final ActivityResultLauncher<String> containerPickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    launchImageCrop(uri);
                } else {
                    awaitingResult = false;
                    sImageFlowActive = false;
                }
            });

    private final ActivityResultLauncher<String[]> pickFileLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                awaitingResult = false;
                if (uri != null) {
                    addSelectedFile(uri);
                }
            });

    private final ActivityResultLauncher<String[]> advancedImportLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                awaitingResult = false;
                if (uri != null) {
                    importAdvancedFile(uri);
                }
            });

    private final ActivityResultLauncher<String> csvExportLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("text/csv"),
                    uri -> {
                        awaitingResult = false;
                        if (uri != null) {
                            exportCsv(uri);
                        }
                    });

    private final ActivityResultLauncher<String> exportFileLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument(
                    "application/octet-stream"), uri -> {
                awaitingResult = false;
                if (uri != null && pendingFileExport != null) {
                    exportAttachment(uri, pendingFileExport);
                }
                pendingFileExport = null;
            });

    private final ActivityResultLauncher<Uri> containerTakePhotoLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (Boolean.TRUE.equals(success) && pendingContainerPhotoUri != null) {
                    launchImageCrop(pendingContainerPhotoUri);
                } else {
                    awaitingResult = false;
                    sImageFlowActive = false;
                }
            });

    private final ActivityResultLauncher<Intent> imageCropLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                Log.d(IMAGE_LOG, "crop result received: code=" + result.getResultCode()
                        + ", data=" + (result.getData() != null));
                awaitingResult = false;
                sImageFlowActive = false;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getParcelableExtra(
                            ImageCropActivity.EXTRA_CROPPED_URI);
                    Log.d(IMAGE_LOG, "crop URI present=" + (uri != null));
                    if (uri != null) {
                        addCroppedImage(uri);
                    }
                }
            });

    private final ActivityResultLauncher<Intent> ocrReviewLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                awaitingResult = false;
                clearOcrCache();
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    VaultItem prefill = new VaultItem(
                            data.getStringExtra(OcrReviewActivity.EXTRA_NAME),
                            data.getStringExtra(OcrReviewActivity.EXTRA_LOGIN),
                            data.getStringExtra(OcrReviewActivity.EXTRA_PASSWORD),
                            "", "", "");
                    showEntryDialog(prefill, null);
                }
            });

    private final ActivityResultLauncher<String> linkRemoteLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument(
                    "application/octet-stream"), uri -> {
                if (uri == null) {
                    finishBackupWrite();
                } else {
                    linkRemote(uri);
                }
            });

    private final ActivityResultLauncher<String> backupLauncher =
            registerForActivityResult(new ActivityResultContracts.CreateDocument(
                    "application/octet-stream"), uri -> {
                if (uri == null) {
                    finishBackupWrite();
                } else {
                    exportBackup(uri);
                }
            });

    private final ActivityResultLauncher<Intent> settingsLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        awaitingResult = false;
                        scheduleAutoLock();
                        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                            handleSettingsAction(result.getData().getStringExtra(
                                    SettingsActivity.EXTRA_ACTION));
                        } else if (unlocked) {
                            checkRemoteBackupOnOpen();
                        }
                    });

    private final ActivityResultLauncher<Intent> autofillSetupLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        awaitingResult = false;
                        scheduleAutoLock();
                        toast(R.string.msg_autofill_setup_returned);
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AutofillEntryFlow.NewEntry pendingEntry = AutofillEntryFlow.consumePendingEntry(
                getIntent().getStringExtra(EXTRA_AUTOFILL_CREATE_TOKEN));
        if (pendingEntry != null) {
            pendingAutofillTitle = pendingEntry.title;
            pendingAutofillUrl = pendingEntry.url;
            pendingAutofillPackage = pendingEntry.appPackageName;
        }
        getIntent().removeExtra(EXTRA_AUTOFILL_CREATE_TOKEN);
        // We handle edge-to-edge insets ourselves so no control is ever hidden behind the
        // status bar or the navigation bar.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);
        if (savedInstanceState != null) {
            // Restore in-flight capture state so a camera-triggered Activity recreation does
            // not lose the photo URI or wrongly auto-lock during the OCR flow.
            pendingPhotoUri = savedInstanceState.getParcelable(KEY_PENDING_PHOTO);
            if (pendingAutofillTitle == null) {
                pendingAutofillTitle = savedInstanceState.getString(KEY_PENDING_AUTOFILL_TITLE);
                pendingAutofillUrl = savedInstanceState.getString(KEY_PENDING_AUTOFILL_URL);
                pendingAutofillPackage =
                        savedInstanceState.getString(KEY_PENDING_AUTOFILL_PACKAGE);
            }
            awaitingResult = savedInstanceState.getBoolean(KEY_AWAITING, false);
        }
        try {
            repository = new VaultV3Repository(this);
            if (Session.isActive()) {
                restoreSession();
            } else if (!repository.exists()
                    && new File(getFilesDir(), "vault.vlt").isFile()) {
                showFatalError(getString(R.string.err_legacy_vault));
            } else if (repository.exists()) {
                showUnlock();
            } else {
                showFirstRun();
            }
        } catch (GeneralSecurityException | java.io.IOException exception) {
            showFatalError(getString(R.string.err_init));
        }
    }

    private void addScannedDocument(ArrayList<Uri> pages, String title) {
        if (pages.isEmpty() || pages.size() > VaultItem.MAX_DOCUMENT_PAGES) {
            deleteTemporaryDocumentPages(pages);
            toast(R.string.document_max_pages);
            return;
        }
        awaitingResult = true;
        showProgressDialog(R.string.progress_document_title, R.string.progress_document_message);
        try {
            ioExecutor.execute(() -> {
                List<PendingVaultAsset> pending = new ArrayList<>(pages.size());
                try {
                    List<String> pageIds = new ArrayList<>(pages.size());
                    for (int index = 0; index < pages.size(); index++) {
                        pageIds.add(newObjectId());
                    }
                    VaultItem item = VaultItem.documentReference(title.trim(), pageIds);
                    int documentBytes = 0;
                    for (int index = 0; index < pages.size(); index++) {
                        byte[] contents;
                        try (java.io.InputStream input =
                                     getContentResolver().openInputStream(pages.get(index))) {
                            if (input == null) {
                                throw new IOException("Document scan page is unavailable");
                            }
                            contents = readLimited(input, VaultImageProcessor.MAX_IMAGE_BYTES);
                        }
                        try {
                            if (contents.length > MAX_DOCUMENT_BYTES - documentBytes) {
                                throw new VaultSizeLimitException(
                                        "Document exceeds the attachment limit");
                            }
                            documentBytes += contents.length;
                            pending.add(new PendingVaultAsset(pageIds.get(index), item.entryId,
                                    VaultObjectRef.Type.DOCUMENT_PAGE, "image/jpeg", contents));
                        } finally {
                            Crypto.wipe(contents);
                        }
                    }
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.add(item);
                    List<PendingVaultAsset> savePending = pending;
                    pending = null;
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        saveData(new VaultData(items), savePending);
                    });
                } catch (VaultSizeLimitException exception) {
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_document_page_size);
                    });
                } catch (IOException | IllegalArgumentException exception) {
                    Log.e(IMAGE_LOG, "document import failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_image);
                    });
                } finally {
                    if (pending != null) {
                        clearPending(pending);
                    }
                    deleteTemporaryDocumentPages(pages);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            deleteTemporaryDocumentPages(pages);
            toast(R.string.err_image);
        }
    }

    private void deleteTemporaryDocumentPages(List<Uri> pages) {
        for (Uri uri : pages) {
            if (uri != null && getPackageName().concat(".fileprovider").equals(uri.getAuthority())) {
                try {
                    getContentResolver().delete(uri, null, null);
                } catch (SecurityException | IllegalArgumentException exception) {
                    Log.w(IMAGE_LOG, "could not remove temporary document page");
                }
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelable(KEY_PENDING_PHOTO, pendingPhotoUri);
        outState.putString(KEY_PENDING_AUTOFILL_TITLE, pendingAutofillTitle);
        outState.putString(KEY_PENDING_AUTOFILL_URL, pendingAutofillUrl);
        outState.putString(KEY_PENDING_AUTOFILL_PACKAGE, pendingAutofillPackage);
        outState.putBoolean(KEY_AWAITING, awaitingResult);
    }

    /** Restores an in-memory session that survived Activity recreation (e.g. after OCR). */
    private void restoreSession() throws GeneralSecurityException, IOException {
        sessionTruePin = Session.pin();
        deviceAuthenticatedSession = Session.isDeviceAuthenticatedSession();
        sessionRecoveredPrevious = Session.isRecoveredPrevious();
        currentData = Session.data();
        sessionDek = Session.dek();
        byte[] qrSecret = Session.recoverySecret();
        if (qrSecret != null) {
            try {
                repository.rememberRecoverySecret(qrSecret);
            } finally {
                Arrays.fill(qrSecret, (byte) 0);
            }
        }
        unlocked = true;
        showVault();
    }

    @Override
    protected void onStop() {
        super.onStop();
        Log.d(IMAGE_LOG, "MainActivity.onStop unlocked=" + unlocked
                + ", awaitingResult=" + awaitingResult
                + ", imageFlowActive=" + sImageFlowActive
                + ", lockOnBackground=" + lockOnBackground());
        if (unlocked && lockOnBackground() && !awaitingResult && !sImageFlowActive) {
            Log.d(IMAGE_LOG, "locking because activity stopped outside an intentional flow");
            lock();
            return;
        }
        // Remember when we went to background so the inactivity timeout can apply.
        sBackgroundedElapsed = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Log.d(IMAGE_LOG, "MainActivity.onStart sessionActive=" + Session.isActive()
                + ", unlocked=" + unlocked);
        if (unlocked) {
            long backgrounded = sBackgroundedElapsed;
            int minutes = autoLockMinutes();
            if (minutes > 0 && backgrounded > 0
                    && SystemClock.elapsedRealtime() - backgrounded >= minutes * 60_000L) {
                lock();
            } else {
                scheduleAutoLock();
            }
        }
        sBackgroundedElapsed = 0;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingPreviewFile != null) {
            cleanupPendingPreview();
            awaitingResult = false;
            if (pendingPreviewRecoveredPrevious) {
                pendingPreviewRecoveredPrevious = false;
                toast(R.string.msg_recovered_previous_resource);
                notifyPreviousResourceRecovered();
            }
        }
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        if (unlocked) {
            scheduleAutoLock();
        }
    }

    /** (Re)starts the inactivity timer according to the configured timeout. */
    private void scheduleAutoLock() {
        inactivityHandler.removeCallbacks(lockRunnable);
        int minutes = autoLockMinutes();
        if (minutes > 0 && unlocked) {
            inactivityHandler.postDelayed(lockRunnable, minutes * 60_000L);
        }
    }

    private int autoLockMinutes() {
        return AppSettings.autoLockMinutes(this);
    }

    private boolean lockOnBackground() {
        return AppSettings.lockOnBackground(this);
    }

    @Override
    protected void onDestroy() {
        Log.d(IMAGE_LOG, "MainActivity.onDestroy finishing=" + isFinishing());
        hideProgressDialog();
        super.onDestroy();
        ioExecutor.shutdownNow();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        IntentResult scan = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (scan != null) {
            awaitingResult = false;
            if (scan.getContents() != null && recoveryPayloadField != null) {
                if (scanningPassphraseQr) {
                    try {
                        PassphraseQrPayload payload =
                                PassphraseQrPayload.fromQrString(scan.getContents());
                        recoveryPinField.setText(new String(payload.passphrase));
                        Arrays.fill(payload.passphrase, '\0');
                    } catch (IOException | IllegalArgumentException exception) {
                        toast(R.string.err_recovery);
                    }
                } else {
                    recoveryPayloadField.setText(scan.getContents());
                }
            }
            scanningPassphraseQr = false;
            return;
        }
        if (requestCode == REQUEST_VAULT_FILE) {
            awaitingResult = false;
        }
        if (requestCode == REQUEST_VAULT_FILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            selectedRecoveryVaultUri = data.getData();
            if (recoveryFileStatus != null) {
                recoveryFileStatus.setVisibility(View.VISIBLE);
                recoveryFileStatus.setText(R.string.action_pick_file);
            }
        }
    }

    // region First run / unlock

    private void showFirstRun() {
        unlocked = false;
        setScreen(R.layout.screen_first_run);
        TextInputEditText pin = findViewById(R.id.editPin);
        TextInputEditText confirm = findViewById(R.id.editConfirm);
        findViewById(R.id.btnRecovery).setOnClickListener(view -> showRecoveryImport());
        findViewById(R.id.btnCreate).setOnClickListener(view -> {
            if (!ensureDeviceCredentialConfigured()) {
                return;
            }
            char[] first = text(pin);
            char[] second = text(confirm);
            if (!PinPolicy.isValid(first) || !Arrays.equals(first, second)) {
                toast(R.string.err_pin_mismatch);
                clear(first);
                clear(second);
                return;
            }
            awaitingResult = true;
            showProgressDialog(R.string.progress_create_title,
                    R.string.progress_create_message);
            try {
                ioExecutor.execute(() -> {
                    try {
                        repository.create(first);
                        char[] confirmedPin = first.clone();
                        runOnUiThread(() -> {
                            hideProgressDialog();
                            awaitingResult = false;
                            sessionTruePin = confirmedPin;
                            showInitialRecoveryQrDialog();
                            showUnlock();
                        });
                    } catch (GeneralSecurityException | java.io.IOException exception) {
                        Log.e(IMAGE_LOG, "vault creation failed: "
                                + exception.getClass().getSimpleName());
                        runOnUiThread(() -> {
                            hideProgressDialog();
                            awaitingResult = false;
                            toast(R.string.err_create);
                        });
                    } finally {
                        clear(first);
                        clear(second);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException exception) {
                hideProgressDialog();
                awaitingResult = false;
                clear(first);
                clear(second);
                Log.e(IMAGE_LOG, "vault creation could not be scheduled", exception);
                toast(R.string.err_create);
            }
        });
    }

    private void showUnlock() {
        unlocked = false;
        setScreen(R.layout.screen_unlock);
        TextView versionInfo = findViewById(R.id.versionInfo);
        versionInfo.setText(getString(R.string.version_info, BuildConfig.VERSION_NAME,
                VaultV3Format.CONTAINER_FORMAT_VERSION));
        // Android presents strong biometrics first and the secure screen credential as fallback.
        findViewById(R.id.tilPin).setVisibility(View.GONE);
        findViewById(R.id.btnUnlock).setVisibility(View.GONE);
        findViewById(R.id.btnBiometric).setOnClickListener(view -> authenticateDevice());
        findViewById(R.id.btnRecovery).setOnClickListener(view -> showRecoveryImport());
    }

    private boolean ensureDeviceCredentialConfigured() {
        KeyguardManager keyguardManager = getSystemService(KeyguardManager.class);
        if (keyguardManager != null && keyguardManager.isDeviceSecure()) {
            return true;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.device_lock_required_title)
                .setMessage(R.string.device_lock_required_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_open_security_settings, (dialog, which) ->
                        startActivity(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS)))
                .show();
        return false;
    }

    private void authenticateDevice() {
        if (!ensureDeviceCredentialConfigured()) {
            return;
        }
        try {
            Cipher cipher = repository.prepareDeviceAuthCipher();
            Executor executor = this::runOnUiThread;
            BiometricPrompt prompt = DeviceAuthenticationPrompt.builder(this,
                    getString(R.string.action_biometric),
                    getString(R.string.app_tagline)).build();
            prompt.authenticate(new BiometricPrompt.CryptoObject(cipher),
                    new CancellationSignal(), executor,
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            awaitingResult = true;
                            showProgressDialog(R.string.progress_unlock_title,
                                    R.string.progress_unlock_message);
                            try {
                                ioExecutor.execute(() -> {
                                    try {
                                        VaultV3Repository.OpenResult opened =
                                                repository.openWithDeviceAuth(
                                                        result.getCryptoObject().getCipher());
                                        runOnUiThread(() -> {
                                            hideProgressDialog();
                                            awaitingResult = false;
                                            clearSession();
                                            deviceAuthenticatedSession = true;
                                            currentData = opened.data;
                                            sessionDek = opened.copyDek();
                                            sessionRecoveredPrevious = opened.recoveredPrevious;
                                            showVault();
                                            opened.clear();
                                        });
                                    } catch (GeneralSecurityException
                                             | java.io.IOException exception) {
                                        Log.e(IMAGE_LOG, "vault unlock failed: "
                                                + exception.getClass().getSimpleName());
                                        runOnUiThread(() -> {
                                            hideProgressDialog();
                                            awaitingResult = false;
                                            toast(R.string.err_open);
                                        });
                                    }
                                });
                            } catch (java.util.concurrent.RejectedExecutionException exception) {
                                hideProgressDialog();
                                awaitingResult = false;
                                Log.e(IMAGE_LOG, "vault unlock could not be scheduled", exception);
                                toast(R.string.err_open);
                            }
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            // The user dismissed device authentication.
                        }
                    });
        } catch (GeneralSecurityException | java.io.IOException exception) {
            toast(R.string.err_biometric);
        }
    }

    // endregion

    // region Vault list

    private void showVault() {
        unlocked = true;
        setScreen(R.layout.screen_list);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_sort) {
                showSortChooser();
                return true;
            }
            if (item.getItemId() == R.id.action_open_menu) {
                showListMenu();
                return true;
            }
            return false;
        });

        RecyclerView recycler = findViewById(R.id.recycler);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PasswordAdapter(new PasswordAdapter.Listener() {
            @Override
            public void onOpen(VaultItem item) {
                showDetails(item);
            }

            @Override
            public void onCopyPassword(VaultItem item) {
                copyToClipboard(item.title, item.password);
            }

            @Override
            public void onToggleFavorite(VaultItem item) {
                toggleFavorite(item);
            }

            @Override
            public void onLoadThumbnail(VaultItem item, ImageView target) {
                loadThumbnail(item, target);
            }
        });
        recycler.setAdapter(adapter);

        TabLayout categoryTabs = findViewById(R.id.categoryTabs);
        categoryTabs.addTab(categoryTabs.newTab().setText(R.string.category_passwords), false);
        categoryTabs.addTab(categoryTabs.newTab().setText(R.string.category_files_images), false);
        categoryTabs.addTab(categoryTabs.newTab().setText(R.string.category_documents), false);
        categoryTabs.addTab(categoryTabs.newTab().setText(
                R.string.category_emergency_passwords), false);
        categoryTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                selectedCategory = tab.getPosition();
                toolbar.setTitle(tab.getText());
                renderList();
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });
        categoryTabs.selectTab(categoryTabs.getTabAt(selectedCategory));

        TextInputEditText search = findViewById(R.id.editSearch);
        search.addTextChangedListener(new SimpleWatcher(value -> {
            searchQuery = value;
            renderList();
        }));

        findViewById(R.id.fabAdd).setOnClickListener(view -> addToSelectedCategory());
        renderList();
        Session.set(sessionTruePin, currentData, deviceAuthenticatedSession, sessionDek);
        Session.setRecoveredPrevious(sessionRecoveredPrevious);
        byte[] qrSecret = repository.copyRecoverySecret();
        Session.setRecoverySecret(qrSecret);
        Crypto.wipe(qrSecret);
        scheduleAutoLock();
        if (sessionRecoveredPrevious) {
            showRecoveredPreviousDialog();
        } else {
            scheduleOrphanCollection();
            if (!showPendingAutofillEntry()) {
                maybePromptAutofillSetup();
            }
            checkRemoteBackupOnOpen();
        }
    }

    private boolean showPendingAutofillEntry() {
        if (pendingAutofillTitle == null) {
            return false;
        }
        String title = pendingAutofillTitle;
        String url = pendingAutofillUrl == null ? "" : pendingAutofillUrl;
        String appPackage = pendingAutofillPackage == null ? "" : pendingAutofillPackage;
        pendingAutofillTitle = null;
        pendingAutofillUrl = null;
        pendingAutofillPackage = null;
        if (title.trim().isEmpty()
                || (!appPackage.isEmpty() && !VaultItem.isValidPackageName(appPackage))
                || (appPackage.isEmpty() && AutofillMatcher.hostFromUrl(url) == null)) {
            toast(R.string.autofill_request_failed);
            return true;
        }
        VaultItem prefill = new VaultItem(title, "", "", url, "", "")
                .withAppPackageName(appPackage);
        showEntryDialog(prefill, null);
        return true;
    }

    private void maybePromptAutofillSetup() {
        if (!AutofillSetup.claimFirstPrompt(this)) {
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.autofill_setup_title)
                .setMessage(R.string.autofill_setup_message)
                .setPositiveButton(R.string.action_enable_autofill,
                        (dialog, which) -> launchAutofillSetup())
                .setNegativeButton(R.string.action_later, null)
                .show();
    }

    private void launchAutofillSetup() {
        awaitingResult = true;
        autofillSetupLauncher.launch(AutofillSetup.settingsIntent(this));
    }

    private void showListMenu() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_list_menu, null);
        LinearLayout vaultActions = content.findViewById(R.id.menuVaultActions);
        LinearLayout appActions = content.findViewById(R.id.menuAppActions);
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(content);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);

        androidx.appcompat.widget.PopupMenu menuSource =
                new androidx.appcompat.widget.PopupMenu(this, findViewById(R.id.toolbar));
        getMenuInflater().inflate(R.menu.menu_list, menuSource.getMenu());
        for (int index = 0; index < menuSource.getMenu().size(); index++) {
            android.view.MenuItem item = menuSource.getMenu().getItem(index);
            LinearLayout destination = item.getItemId() == R.id.action_settings
                    || item.getItemId() == R.id.action_tutorial
                    || item.getItemId() == R.id.action_lock
                    ? appActions : vaultActions;
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_list_menu_action, destination, false);
            ImageView icon = row.findViewById(R.id.menuIcon);
            icon.setImageDrawable(item.getIcon());
            ((TextView) row.findViewById(R.id.menuTitle)).setText(item.getTitle());

            if (item.getItemId() == R.id.action_favorites) {
                MaterialSwitch toggle = row.findViewById(R.id.menuToggle);
                toggle.setVisibility(View.VISIBLE);
                row.findViewById(R.id.menuChevron).setVisibility(View.GONE);
                toggle.setChecked(favoritesOnly);
                item.setChecked(favoritesOnly);
            }

            row.setOnClickListener(view -> {
                dialog.dismiss();
                onMenuItem(item);
            });
            destination.addView(row);
        }
        dialog.show();
    }

    private void requestDocumentScan() {
        if (awaitingResult || saveInProgress) {
            toast(R.string.err_save);
            return;
        }
        Intent intent = new Intent(this, DocumentScanActivity.class);
        awaitingResult = true;
        sImageFlowActive = true;
        documentScanLauncher.launch(intent);
    }

    private void showRecoveredPreviousDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.action_recovery)
                .setMessage(R.string.msg_recovered_previous)
                .setNegativeButton(R.string.action_close, null)
                .setPositiveButton(R.string.action_repair_vault, (dialog, which) -> {
                    if (sessionDek == null) {
                        toast(R.string.err_unlock);
                        return;
                    }
                    byte[] key = sessionDek.clone();
                    awaitingResult = true;
                    ioExecutor.execute(() -> {
                        try {
                            VaultData repaired = repository.repairCurrentFromPrevious(key);
                            runOnUiThread(() -> {
                                currentData = repaired;
                                Session.updateData(currentData);
                                renderList();
                                sessionRecoveredPrevious = false;
                                Session.setRecoveredPrevious(false);
                                awaitingResult = false;
                                toast(R.string.msg_vault_repaired);
                            });
                        } catch (IOException | GeneralSecurityException exception) {
                            String reason = exception.getMessage();
                            runOnUiThread(() -> {
                                awaitingResult = false;
                                showBackupError(getString(R.string.err_recovery), reason);
                            });
                        } finally {
                            Crypto.wipe(key);
                        }
                    });
                })
                .show();
    }

    private boolean onMenuItem(android.view.MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_generator) {
            showGenerator(null);
            return true;
        }
        if (id == R.id.action_health) {
            showHealth();
            return true;
        }
        if (id == R.id.action_advanced_import_export) {
            showAdvancedImportExport();
            return true;
        }
        if (id == R.id.action_favorites) {
            favoritesOnly = !favoritesOnly;
            item.setChecked(favoritesOnly);
            renderList();
            return true;
        }
        if (id == R.id.action_settings) {
            showSettings();
            return true;
        }
        if (id == R.id.action_tutorial) {
            showTutorial();
            return true;
        }
        if (id == R.id.action_lock) {
            lock();
            return true;
        }
        return false;
    }

    private void showAdvancedImportExport() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.advanced_import_export_title)
                .setItems(new CharSequence[]{getString(R.string.advanced_import),
                                getString(R.string.advanced_export_csv)},
                        (dialog, which) -> {
                            if (which == 0) {
                                awaitingResult = true;
                                advancedImportLauncher.launch(new String[]{"text/*",
                                        "application/json", "application/xml",
                                        "application/zip", "*/*"});
                            } else {
                                warnBeforeCsvExport();
                            }
                        })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void showProgressDialog(@StringRes int title, @StringRes int message) {
        hideProgressDialog();
        float density = getResources().getDisplayMetrics().density;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontalPadding = Math.round(24 * density);
        content.setPadding(horizontalPadding, Math.round(8 * density),
                horizontalPadding, Math.round(12 * density));

        LinearProgressIndicator progress = new LinearProgressIndicator(this);
        progress.setIndeterminate(true);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        progressParams.bottomMargin = Math.round(16 * density);
        content.addView(progress, progressParams);

        TextView status = new TextView(this);
        status.setText(message);
        status.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        content.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        progressDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setView(content)
                .create();
        progressDialog.setCancelable(false);
        progressDialog.setCanceledOnTouchOutside(false);
        progressDialog.show();
    }

    private void hideProgressDialog() {
        if (progressDialog != null) {
            progressDialog.dismiss();
            progressDialog = null;
        }
    }

    private void warnBeforeCsvExport() {
        boolean hasLoginEntries = false;
        for (VaultItem item : currentData.items) {
            if (VaultItem.TYPE_LOGIN.equals(item.type)) {
                hasLoginEntries = true;
                break;
            }
        }
        if (!hasLoginEntries) {
            toast(R.string.msg_csv_nothing_to_export);
            return;
        }
        String warning = getString(R.string.csv_plaintext_warning);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.csv_plaintext_title)
                .setMessage(warning)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_export, (dialog, which) -> {
                    awaitingResult = true;
                    csvExportLauncher.launch("vault-export.csv");
                })
                .show();
    }

    private void importAdvancedFile(Uri uri) {
        if (sessionRecoveredPrevious) {
            toast(R.string.err_recovered_read_only);
            return;
        }
        awaitingResult = true;
        showProgressDialog(R.string.progress_import_title, R.string.progress_import_message);
        try {
            ioExecutor.execute(() -> {
                byte[] bytes = null;
                String filename = getDisplayName(uri);
                try {
                    long declaredSize = declaredFileSize(uri);
                    if (declaredSize > AdvancedImportExport.MAX_IMPORT_BYTES) {
                        throw new AdvancedImportExport.ImportSizeException(
                                "Import file exceeds the configured size limit");
                    }
                    bytes = AdvancedImportExport.readBounded(
                            getContentResolver().openInputStream(uri));
                    AdvancedImportExport.ParsedImport parsed =
                            AdvancedImportExport.parse(filename, bytes);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        handleAdvancedImport(parsed);
                    });
                } catch (AdvancedImportExport.PasswordRequiredException exception) {
                    byte[] encryptedBytes = bytes;
                    bytes = null;
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        requestXlsxPassword(filename, encryptedBytes);
                    });
                } catch (AdvancedImportExport.ImportSizeException exception) {
                    Log.w(IMAGE_LOG, "advanced import exceeded its size limit");
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_import_size);
                    });
                } catch (AdvancedImportExport.XlsxRowWidthException exception) {
                    Log.w(IMAGE_LOG, "advanced import spreadsheet has data beyond its headers");
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_import_xlsx_row_width);
                    });
                } catch (IOException | SecurityException | IllegalArgumentException exception) {
                    Log.w(IMAGE_LOG, "advanced import failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_advanced_import);
                    });
                } finally {
                    Crypto.wipe(bytes);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            Log.w(IMAGE_LOG, "advanced import executor is unavailable");
            toast(R.string.err_advanced_import);
        }
    }

    private void requestXlsxPassword(String filename, byte[] encryptedBytes) {
        TextInputEditText passwordInput = new TextInputEditText(this);
        passwordInput.setSingleLine(true);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setHint(R.string.import_xlsx_password_hint);
        float density = getResources().getDisplayMetrics().density;
        LinearLayout container = new LinearLayout(this);
        container.setPadding((int) (24 * density), (int) (8 * density),
                (int) (24 * density), 0);
        container.addView(passwordInput);

        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.import_xlsx_password_title)
                .setView(container)
                .setNegativeButton(R.string.action_cancel, (ignored, which) -> {
                    awaitingResult = false;
                    Arrays.fill(encryptedBytes, (byte) 0);
                })
                .setPositiveButton(R.string.action_continue, null)
                .setOnCancelListener(ignored -> {
                    awaitingResult = false;
                    Arrays.fill(encryptedBytes, (byte) 0);
                })
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(
                androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String password = passwordInput.getText() == null
                    ? "" : passwordInput.getText().toString();
            passwordInput.setText(null);
            dialog.dismiss();
            parseEncryptedXlsx(filename, encryptedBytes, password);
        }));
        dialog.show();
    }

    private void parseEncryptedXlsx(String filename, byte[] encryptedBytes, String password) {
        awaitingResult = true;
        showProgressDialog(R.string.progress_import_title, R.string.progress_import_message);
        try {
            ioExecutor.execute(() -> {
                boolean[] keepEncryptedBytes = {false};
                try {
                    AdvancedImportExport.ParsedImport parsed =
                            AdvancedImportExport.parse(filename, encryptedBytes, password);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        handleAdvancedImport(parsed);
                    });
                } catch (AdvancedImportExport.InvalidPasswordException exception) {
                    keepEncryptedBytes[0] = true;
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        toast(R.string.import_xlsx_password_incorrect);
                        requestXlsxPassword(filename, encryptedBytes);
                    });
                } catch (AdvancedImportExport.XlsxRowWidthException exception) {
                    Log.w(IMAGE_LOG, "password-protected spreadsheet has data beyond its headers");
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_import_xlsx_row_width);
                    });
                } catch (IOException | SecurityException | IllegalArgumentException exception) {
                    Log.w(IMAGE_LOG, "password-protected Excel import failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_advanced_import);
                    });
                } finally {
                    if (!keepEncryptedBytes[0]) {
                        Arrays.fill(encryptedBytes, (byte) 0);
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            Arrays.fill(encryptedBytes, (byte) 0);
            Log.w(IMAGE_LOG, "advanced import executor is unavailable");
            toast(R.string.err_advanced_import);
        }
    }

    private String getDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()
                    && !cursor.isNull(0)) {
                return cursor.getString(0);
            }
        } catch (IllegalArgumentException | UnsupportedOperationException
                 | SecurityException exception) {
            Log.d(IMAGE_LOG, "import provider has no display-name metadata");
        }
        return "";
    }

    private void handleAdvancedImport(AdvancedImportExport.ParsedImport parsed) {
        if (!parsed.items.isEmpty()) {
            showImportPreview(parsed.items, 0, localizedImportWarning(parsed.warning));
        } else if (parsed.tables.size() == 1) {
            showImportMapping(parsed.tables.get(0), localizedImportWarning(parsed.warning));
        } else if (parsed.tables.isEmpty()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.import_preview_title)
                    .setMessage(R.string.import_no_supported_entries)
                    .setPositiveButton(R.string.action_close, null)
                    .show();
        } else {
            String[] names = new String[parsed.tables.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = parsed.tables.get(i).name;
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.import_select_sheet)
                    .setItems(names, (dialog, which) ->
                            showImportMapping(parsed.tables.get(which),
                                    localizedImportWarning(parsed.warning)))
                    .setNegativeButton(R.string.action_cancel, null)
                    .show();
        }
    }

    private void showImportMapping(AdvancedImportExport.Table table, String warning) {
        String[] choices = AdvancedImportExport.mappingChoices(table);
        int[] suggested = AdvancedImportExport.suggestMapping(table);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        float density = getResources().getDisplayMetrics().density;
        fields.setPadding((int) (20 * density), (int) (8 * density),
                (int) (20 * density), (int) (8 * density));
        Spinner[] spinners = new Spinner[suggested.length];
        String[] labels = getResources().getStringArray(R.array.import_mapping_fields);
        for (int i = 0; i < spinners.length; i++) {
            TextView label = new TextView(this);
            label.setText(labels[i]);
            fields.addView(label);
            Spinner spinner = new Spinner(this);
            spinner.setAdapter(new android.widget.ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item, choices));
            spinner.setSelection(suggested[i] + 1);
            fields.addView(spinner);
            spinners[i] = spinner;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.import_map_columns, table.name))
                .setView(scroll)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_continue, (dialog, which) -> {
                    int[] mapping = new int[spinners.length];
                    for (int i = 0; i < spinners.length; i++) {
                        mapping[i] = spinners[i].getSelectedItemPosition() - 1;
                    }
                    awaitingResult = true;
                    showProgressDialog(R.string.progress_import_map_title,
                            R.string.progress_import_map_message);
                    try {
                        ioExecutor.execute(() -> {
                            try {
                                AdvancedImportExport.MappingResult mapped =
                                        AdvancedImportExport.map(table, mapping);
                                runOnUiThread(() -> {
                                    hideProgressDialog();
                                    awaitingResult = false;
                                    showImportPreview(mapped.items, mapped.ignoredRows, warning);
                                });
                            } catch (IOException exception) {
                                runOnUiThread(() -> {
                                    hideProgressDialog();
                                    awaitingResult = false;
                                    toast(R.string.err_advanced_import);
                                });
                            }
                        });
                    } catch (java.util.concurrent.RejectedExecutionException exception) {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_advanced_import);
                    }
                })
                .show();
    }

    private String localizedImportWarning(String warning) {
        if (AdvancedImportExport.WARNING_1PASSWORD_ATTACHMENTS_IGNORED.equals(warning)) {
            return getString(R.string.import_1password_attachments_ignored);
        }
        String ignoredPrefix = AdvancedImportExport.WARNING_BITWARDEN_ITEMS_IGNORED + ":";
        if (warning.startsWith(ignoredPrefix)) {
            try {
                int count = Integer.parseInt(warning.substring(ignoredPrefix.length()));
                return getString(R.string.import_bitwarden_unsupported, count);
            } catch (NumberFormatException exception) {
                Log.w(IMAGE_LOG, "invalid import warning metadata");
            }
        }
        return "";
    }

    private void showImportPreview(List<VaultItem> items, int ignoredRows, String warning) {
        if (items.isEmpty()) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.import_preview_title)
                    .setMessage(getString(R.string.import_empty, ignoredRows))
                    .setPositiveButton(R.string.action_close, null)
                    .show();
            return;
        }
        List<VaultItem> importItems = items;
        int capacity = VaultTextDataCodec.MAX_ITEMS - currentData.items.size();
        if (importItems.size() > capacity) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.import_preview_title)
                    .setMessage(getString(R.string.import_capacity, importItems.size(), capacity))
                    .setPositiveButton(R.string.action_close, null)
                    .show();
            return;
        }
        StringBuilder preview = new StringBuilder();
        preview.append(getString(R.string.import_preview_count, importItems.size()));
        if (ignoredRows > 0) {
            preview.append("\n").append(getString(R.string.import_ignored_rows, ignoredRows));
        }
        if (!warning.isEmpty()) {
            preview.append("\n\n").append(warning);
        }
        preview.append("\n\n");
        int visible = Math.min(importItems.size(), 40);
        for (int i = 0; i < visible; i++) {
            VaultItem item = importItems.get(i);
            preview.append("• ").append(item.username.isEmpty() ? item.title
                    : getString(R.string.import_preview_login, item.title, item.username))
                    .append('\n');
        }
        if (importItems.size() > visible) {
            preview.append(getString(R.string.import_more_titles, importItems.size() - visible));
        }
        preview.append("\n").append(getString(R.string.import_append_confirm));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.import_preview_title)
                .setMessage(preview.toString())
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.import_append, (dialog, which) -> {
                    List<VaultItem> appended = new ArrayList<>(currentData.items);
                    appended.addAll(importItems);
                    importSavePending = true;
                    saveData(new VaultData(appended));
                })
                .show();
    }

    private void exportCsv(Uri uri) {
        VaultData snapshot = currentData;
        awaitingResult = true;
        showProgressDialog(R.string.progress_csv_title, R.string.progress_csv_message);
        try {
            ioExecutor.execute(() -> {
                try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                    if (output == null) {
                        throw new IOException("Unable to open export destination");
                    }
                    AdvancedImportExport.writeCsv(output,
                            snapshot.items);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.msg_csv_exported);
                    });
                } catch (IOException | SecurityException exception) {
                    Log.e(IMAGE_LOG, "CSV export failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_csv_export);
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            toast(R.string.err_csv_export);
        }
    }

    private void renderList() {
        updateCategoryCounts();
        List<VaultItem> filtered = new ArrayList<>();
        String query = searchQuery.trim().toLowerCase(Locale.getDefault());
        for (VaultItem item : currentData.items) {
            if (matchesCategory(item) && (!favoritesOnly || item.favorite)
                    && (query.isEmpty() || matches(item, query))) {
                filtered.add(item);
            }
        }
        VaultListSort.sort(filtered, Locale.getDefault(), AppSettings.sortDescending(this));
        adapter.submit(filtered);
        View empty = findViewById(R.id.emptyState);
        View recycler = findViewById(R.id.recycler);
        boolean isEmpty = filtered.isEmpty();
        empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recycler.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    private void showSortChooser() {
        String[] options = {getString(R.string.sort_name_ascending),
                getString(R.string.sort_name_descending)};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sort_title)
                .setSingleChoiceItems(options, AppSettings.sortDescending(this) ? 1 : 0,
                        (dialog, selected) -> {
                            AppSettings.setSortDescending(this, selected == 1);
                            renderList();
                            dialog.dismiss();
                        })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void updateCategoryCounts() {
        TabLayout tabs = findViewById(R.id.categoryTabs);
        int passwords = 0;
        int filesAndImages = 0;
        int documents = 0;
        int emergencyPasswordGroups = 0;
        for (VaultItem item : currentData.items) {
            if (VaultItem.TYPE_LOGIN.equals(item.type)) {
                passwords++;
            } else if (item.isFile() || item.isImage()) {
                filesAndImages++;
            } else if (item.isDocument()) {
                documents++;
            } else if (item.isEmergencyPasswordGroup()) {
                emergencyPasswordGroups++;
            }
        }
        tabs.getTabAt(CATEGORY_PASSWORDS).setText(
                getString(R.string.category_passwords_count, passwords));
        tabs.getTabAt(CATEGORY_FILES_IMAGES).setText(
                getString(R.string.category_files_images_count, filesAndImages));
        tabs.getTabAt(CATEGORY_DOCUMENTS).setText(
                getString(R.string.category_documents_count, documents));
        tabs.getTabAt(CATEGORY_EMERGENCY_PASSWORDS).setText(
                getString(R.string.category_emergency_passwords_count,
                        emergencyPasswordGroups));
    }

    private boolean matchesCategory(VaultItem item) {
        switch (selectedCategory) {
            case CATEGORY_PASSWORDS:
                return VaultItem.TYPE_LOGIN.equals(item.type);
            case CATEGORY_FILES_IMAGES:
                return item.isFile() || item.isImage();
            case CATEGORY_DOCUMENTS:
                return item.isDocument();
            case CATEGORY_EMERGENCY_PASSWORDS:
                return item.isEmergencyPasswordGroup();
            default:
                return false;
        }
    }

    private static boolean matches(VaultItem item, String query) {
        return item.title.toLowerCase(Locale.getDefault()).contains(query)
                || item.username.toLowerCase(Locale.getDefault()).contains(query)
                || item.url.toLowerCase(Locale.getDefault()).contains(query)
                || item.folder.toLowerCase(Locale.getDefault()).contains(query)
                || item.tags.toLowerCase(Locale.getDefault()).contains(query);
    }

    private void toggleFavorite(VaultItem item) {
        List<VaultItem> items = new ArrayList<>(currentData.items);
        int index = items.indexOf(item);
        if (index < 0) {
            return;
        }
        items.set(index, item.withFavorite(!item.favorite));
        saveData(new VaultData(items));
    }

    private void showHealth() {
        PasswordHealth health = PasswordHealth.analyze(currentData.items);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.health_title)
                .setMessage(getString(R.string.health_summary, health.total,
                        health.weak, health.reused) + "\n\n"
                        + getString(R.string.health_private_note))
                .setPositiveButton(R.string.action_close, null)
                .show();
    }

    // endregion

    // region Entry / details

    private void showDetails(VaultItem item) {
        if (item.isEmergencyPasswordGroup()) {
            showEmergencyPasswordDetails(item);
            return;
        }
        if (item.isDocument()) {
            showDocumentDetails(item);
            return;
        }
        if (item.isImage()) {
            showImageDetails(item);
            return;
        }
        if (item.isFile()) {
            showFileDetails(item);
            return;
        }
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_details, null);
        TextView username = view.findViewById(R.id.valueUsername);
        TextView password = view.findViewById(R.id.valuePassword);
        TextView url = view.findViewById(R.id.valueUrl);
        TextView notes = view.findViewById(R.id.valueNotes);
        TextView totp = view.findViewById(R.id.valueTotp);
        username.setText(item.username.isEmpty() ? "—" : item.username);
        url.setText(item.url.isEmpty() ? "—" : item.url);
        notes.setText(item.notes.isEmpty() ? "—" : item.notes);
        totp.setText("••••••");
        view.findViewById(R.id.rowUrl).setVisibility(item.url.isEmpty() ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.rowNotes).setVisibility(item.notes.isEmpty() ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.rowTotp).setVisibility(item.totpSecret.isEmpty() ? View.GONE : View.VISIBLE);

        final boolean[] shown = {false};
        password.setText(mask(item.password));
        MaterialButton toggle = view.findViewById(R.id.togglePassword);
        toggle.setOnClickListener(v -> {
            shown[0] = !shown[0];
            password.setText(shown[0] ? item.password : mask(item.password));
            toggle.setIconResource(shown[0] ? R.drawable.ic_visibility_off : R.drawable.ic_visibility);
        });
        view.findViewById(R.id.copyUsername).setOnClickListener(v ->
                copyToClipboard(getString(R.string.hint_username), item.username));
        view.findViewById(R.id.copyPassword).setOnClickListener(v ->
                copyToClipboard(item.title, item.password));
        view.findViewById(R.id.btnPasswordHistory).setOnClickListener(v ->
                showPasswordHistory(item));
        final String[] visibleTotp = {null};
        view.findViewById(R.id.showTotp).setOnClickListener(v -> {
            try {
                visibleTotp[0] = Totp.code(item.totpSecret, System.currentTimeMillis());
                totp.setText(visibleTotp[0]);
            } catch (GeneralSecurityException | IllegalArgumentException exception) {
                totp.setText("—");
                toast(R.string.totp_invalid);
            }
        });
        view.findViewById(R.id.copyTotp).setOnClickListener(v -> {
            if (visibleTotp[0] == null) {
                toast(R.string.action_show_totp);
            } else {
                copyToClipboard(getString(R.string.totp_label), visibleTotp[0]);
            }
        });

        new MaterialAlertDialogBuilder(this)
                .setTitle(item.title.isEmpty() ? "—" : item.title)
                .setView(view)
                .setNeutralButton(R.string.action_edit, (d, w) -> showEntryDialog(item, item))
                .setNegativeButton(R.string.action_delete, (d, w) -> confirmDelete(item))
                .setPositiveButton(R.string.action_close, null)
                .show();
    }

    private void showEmergencyPasswordDetails(VaultItem item) {
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_emergency_passwords, null);
        LinearLayout passwordList = view.findViewById(R.id.emergencyPasswordList);
        View passwordScroll = view.findViewById(R.id.emergencyPasswordScroll);
        TextView emptyState = view.findViewById(R.id.emergencyPasswordEmpty);
        TextInputEditText newPassword = view.findViewById(R.id.editEmergencyPassword);
        com.google.android.material.textfield.TextInputLayout passwordLayout =
                view.findViewById(R.id.inputEmergencyPassword);
        LayoutInflater inflater = LayoutInflater.from(this);
        boolean hasPasswords = !item.emergencyPasswords.isEmpty();
        emptyState.setVisibility(hasPasswords ? View.GONE : View.VISIBLE);
        passwordScroll.setVisibility(hasPasswords ? View.VISIBLE : View.GONE);

        final AlertDialog[] detailsDialog = {null};
        for (int index = 0; index < item.emergencyPasswords.size(); index++) {
            final int passwordIndex = index;
            String emergencyPassword = item.emergencyPasswords.get(index);
            View row = inflater.inflate(R.layout.item_emergency_password, passwordList, false);
            TextView value = row.findViewById(R.id.emergencyPasswordValue);
            MaterialButton toggle = row.findViewById(R.id.toggleEmergencyPassword);
            MaterialButton copy = row.findViewById(R.id.copyEmergencyPassword);
            MaterialButton delete = row.findViewById(R.id.deleteEmergencyPassword);
            final boolean[] shown = {false};
            value.setText(mask(emergencyPassword));
            toggle.setOnClickListener(button -> {
                shown[0] = !shown[0];
                value.setText(shown[0] ? emergencyPassword : mask(emergencyPassword));
                toggle.setIconResource(shown[0]
                        ? R.drawable.ic_visibility_off : R.drawable.ic_visibility);
                toggle.setContentDescription(getString(shown[0]
                        ? R.string.action_hide : R.string.action_show));
            });
            copy.setOnClickListener(button ->
                    copyToClipboard(item.title, emergencyPassword));
            delete.setOnClickListener(button -> new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.emergency_password_delete_title)
                    .setMessage(getString(R.string.emergency_password_delete_message,
                            passwordIndex + 1))
                    .setNegativeButton(R.string.action_cancel, null)
                    .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                        List<String> passwords = new ArrayList<>(item.emergencyPasswords);
                        passwords.remove(passwordIndex);
                        detailsDialog[0].dismiss();
                        saveEmergencyPasswords(item, passwords);
                    })
                    .show());
            passwordList.addView(row);
        }
        if (item.emergencyPasswords.size() >= 4) {
            android.view.ViewGroup.LayoutParams scrollParams = passwordScroll.getLayoutParams();
            scrollParams.height = Math.round(240 * getResources().getDisplayMetrics().density);
            passwordScroll.setLayoutParams(scrollParams);
        }

        View addButton = view.findViewById(R.id.btnAddEmergencyPassword);
        addButton.setOnClickListener(button -> {
            String password = str(newPassword);
            if (password.isEmpty()) {
                passwordLayout.setError(getString(R.string.err_emergency_password_empty));
                return;
            }
            passwordLayout.setError(null);
            if (item.emergencyPasswords.size() >= VaultItem.MAX_EMERGENCY_PASSWORDS) {
                toast(R.string.err_emergency_password_limit);
                return;
            }
            List<String> passwords = new ArrayList<>(item.emergencyPasswords);
            passwords.add(password);
            detailsDialog[0].dismiss();
            saveEmergencyPasswords(item, passwords);
        });

        detailsDialog[0] = new MaterialAlertDialogBuilder(this)
                .setTitle(item.title.isEmpty() ? "—" : item.title)
                .setView(view)
                .setNeutralButton(R.string.action_delete, (dialog, which) -> confirmDelete(item))
                .setPositiveButton(R.string.action_close, null)
                .show();
    }

    private void saveEmergencyPasswords(VaultItem group, List<String> passwords) {
        List<VaultItem> items = new ArrayList<>(currentData.items);
        for (int index = 0; index < items.size(); index++) {
            VaultItem currentGroup = items.get(index);
            if (currentGroup.entryId.equals(group.entryId)) {
                items.set(index, currentGroup.withEmergencyPasswords(passwords));
                saveData(new VaultData(items));
                return;
            }
        }
        toast(R.string.err_save);
    }

    private void showPasswordHistory(VaultItem item) {
        int visibleCount = item.passwordHistory.size();
        if (visibleCount == 0) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.password_history_title)
                    .setMessage(R.string.password_history_empty)
                    .setPositiveButton(R.string.action_close, null)
                    .show();
            return;
        }
        String[] entries = new String[visibleCount];
        for (int i = 0; i < entries.length; i++) {
            entries[i] = getString(R.string.password_history_entry, i + 1);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.password_history_title)
                .setItems(entries, (dialog, which) ->
                        showPreviousPassword(item, which))
                .setNegativeButton(R.string.action_close, null)
                .show();
    }

    private void showPreviousPassword(VaultItem item, int index) {
        String previousPassword = item.passwordHistory.get(index);
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.password_history_entry, index + 1))
                .setMessage(previousPassword)
                .setNegativeButton(R.string.action_close, null)
                .setPositiveButton(R.string.action_copy, (dialog, which) ->
                        copyToClipboard(item.title, previousPassword))
                .show();
    }

    private void showImageDetails(VaultItem item) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_image_details, null);
        ImageView image = view.findViewById(R.id.imagePreview);
        enableDoubleTapFullscreen(image);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(item.title)
                .setView(view)
                .setNegativeButton(R.string.action_delete, (d, which) -> {
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.remove(item);
                    saveData(new VaultData(items));
                })
                .setPositiveButton(R.string.action_close, null)
                .create();
        dialog.show();
        loadImagePreview(item, image, dialog);
    }

    private void enableDoubleTapFullscreen(ImageView preview) {
        enablePreviewGestures(preview, () -> {
            if (preview.getDrawable() instanceof BitmapDrawable) {
                showFullscreenImage(((BitmapDrawable) preview.getDrawable()).getBitmap());
            }
        }, null);
    }

    private void enablePreviewGestures(ImageView preview, Runnable doubleTap,
                                       HorizontalPageSwipe pageSwipe) {
        GestureDetector gestureDetector = new GestureDetector(this,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent event) {
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent event) {
                        doubleTap.run();
                        return true;
                    }
                });
        preview.setClickable(true);
        preview.setOnTouchListener((view, event) -> {
            gestureDetector.onTouchEvent(event);
            if (pageSwipe != null) {
                pageSwipe.onTouchEvent(event);
            }
            return true;
        });
    }

    private void showFullscreenImage(Bitmap bitmap) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_image_fullscreen, null);
        ZoomableImageView image = content.findViewById(R.id.fullscreenImage);
        image.setImageBitmap(bitmap);
        content.findViewById(R.id.closeFullscreenImage).setOnClickListener(view -> dialog.dismiss());
        dialog.setContentView(content);
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawableResource(android.R.color.black);
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            WindowCompat.setDecorFitsSystemWindows(window, true);
        }
    }

    private void showDocumentDetails(VaultItem item) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_document_details, null);
        ImageView image = view.findViewById(R.id.documentPagePreview);
        TextView pageNumber = view.findViewById(R.id.documentPageNumber);
        MaterialButton previous = view.findViewById(R.id.documentPreviousPage);
        MaterialButton next = view.findViewById(R.id.documentNextPage);
        view.findViewById(R.id.documentSwipeHint).setVisibility(
                item.documentPageIds.size() > 1 ? View.VISIBLE : View.GONE);
        int[] pageIndex = {0};
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(item.title)
                .setView(view)
                .setNegativeButton(R.string.action_delete, (d, which) -> {
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.remove(item);
                    saveData(new VaultData(items));
                })
                .setPositiveButton(R.string.action_close, null)
                .create();

        Runnable showPage = () -> {
            pageNumber.setText(getString(R.string.document_page_counter,
                    pageIndex[0] + 1, item.documentPageIds.size()));
            previous.setEnabled(pageIndex[0] > 0);
            next.setEnabled(pageIndex[0] < item.documentPageIds.size() - 1);
            image.setImageDrawable(null);
            loadDocumentPage(item, pageIndex[0], image, pageIndex, dialog);
        };
        Runnable previousPage = () -> {
            if (pageIndex[0] > 0) {
                pageIndex[0]--;
                showPage.run();
            }
        };
        Runnable nextPage = () -> {
            if (pageIndex[0] < item.documentPageIds.size() - 1) {
                pageIndex[0]++;
                showPage.run();
            }
        };
        previous.setOnClickListener(v -> previousPage.run());
        next.setOnClickListener(v -> nextPage.run());
        enablePreviewGestures(image, () -> {
            if (image.getDrawable() instanceof BitmapDrawable) {
                showFullscreenDocument(item, pageIndex, image, dialog, showPage);
            }
        }, new HorizontalPageSwipe(getResources().getDisplayMetrics().density,
                previousPage, nextPage));
        dialog.show();
        showPage.run();
    }

    private void showFullscreenDocument(VaultItem item, int[] pageIndex, ImageView preview,
                                        Dialog previewDialog, Runnable refreshPreview) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_image_fullscreen, null);
        ZoomableImageView image = content.findViewById(R.id.fullscreenImage);
        TextView counter = content.findViewById(R.id.fullscreenPageNumber);
        int initialPage = pageIndex[0];
        image.setImageBitmap(((BitmapDrawable) preview.getDrawable()).getBitmap());
        counter.setVisibility(View.VISIBLE);
        Runnable updateCounter = () -> counter.setText(getString(R.string.document_page_counter,
                pageIndex[0] + 1, item.documentPageIds.size()));
        Runnable showPage = () -> {
            updateCounter.run();
            image.clearImage();
            loadDocumentPage(item, pageIndex[0], image, pageIndex, dialog);
        };
        image.setPageSwipeActions(() -> {
            if (pageIndex[0] > 0) {
                pageIndex[0]--;
                showPage.run();
            }
        }, () -> {
            if (pageIndex[0] < item.documentPageIds.size() - 1) {
                pageIndex[0]++;
                showPage.run();
            }
        });
        updateCounter.run();
        content.findViewById(R.id.closeFullscreenImage).setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(ignored -> {
            if (pageIndex[0] != initialPage && previewDialog.isShowing() && unlocked) {
                refreshPreview.run();
            }
        });
        dialog.setContentView(content);
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawableResource(android.R.color.black);
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            WindowCompat.setDecorFitsSystemWindows(window, true);
        }
    }

    private void loadDocumentPage(VaultItem item, int page, ImageView target,
                                 int[] selectedPage,
                                 Dialog dialog) {
        if (sessionDek == null) {
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        String pageId = item.documentPageIds.get(page);
        awaitingResult = true;
        showProgressDialog(R.string.progress_preview_title, R.string.progress_preview_message);
        ioExecutor.execute(() -> {
            byte[] jpeg = null;
            Bitmap bitmap = null;
            try {
                VaultV3Repository.ResourceResult resource = repository.readResource(key,
                        pageId, item.entryId, VaultObjectRef.Type.DOCUMENT_PAGE);
                jpeg = resource.plaintext;
                bitmap = VaultImageProcessor.decodeForDisplay(jpeg,
                        VaultImageProcessor.MAX_IMAGE_BYTES, 2048);
                Bitmap decoded = bitmap;
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    scheduleAutoLock();
                    if (unlocked && dialog.isShowing() && selectedPage[0] == page) {
                        target.setImageBitmap(decoded);
                        if (resource.recoveredPrevious) {
                            notifyPreviousResourceRecovered();
                        }
                    } else {
                        decoded.recycle();
                    }
                });
            } catch (IOException | GeneralSecurityException | IllegalArgumentException exception) {
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    scheduleAutoLock();
                    if (dialog.isShowing() && selectedPage[0] == page) {
                        toast(R.string.err_image);
                    }
                });
                if (bitmap != null) {
                    bitmap.recycle();
                }
            } finally {
                Crypto.wipe(jpeg);
                Crypto.wipe(key);
            }
        });
    }

    private void loadImagePreview(VaultItem item, ImageView target,
                                  androidx.appcompat.app.AlertDialog dialog) {
        if (sessionDek == null) {
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        awaitingResult = true;
        showProgressDialog(R.string.progress_preview_title, R.string.progress_preview_message);
        ioExecutor.execute(() -> {
            byte[] jpeg = null;
            Bitmap bitmap = null;
            try {
                VaultV3Repository.ResourceResult resource = repository.readResource(key,
                        item.attachmentId, item.entryId, VaultObjectRef.Type.IMAGE);
                jpeg = resource.plaintext;
                bitmap = VaultImageProcessor.decodeForDisplay(jpeg,
                        VaultImageProcessor.MAX_IMAGE_BYTES, 2048);
                Bitmap decoded = bitmap;
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    scheduleAutoLock();
                    if (unlocked && dialog.isShowing()) {
                        target.setImageBitmap(decoded);
                        if (resource.recoveredPrevious) {
                            notifyPreviousResourceRecovered();
                        }
                    } else {
                        decoded.recycle();
                    }
                });
            } catch (IOException | GeneralSecurityException | IllegalArgumentException exception) {
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    scheduleAutoLock();
                    if (dialog.isShowing()) {
                        toast(R.string.err_image);
                    }
                });
                if (bitmap != null) {
                    bitmap.recycle();
                }
            } finally {
                Crypto.wipe(jpeg);
                Crypto.wipe(key);
            }
        });
    }

    private void loadThumbnail(VaultItem item, ImageView target) {
        if (sessionDek == null || item.thumbnailId == null) {
            return;
        }
        byte[] key = sessionDek.clone();
        ioExecutor.execute(() -> {
            byte[] jpeg = null;
            Bitmap bitmap = null;
            try {
                VaultV3Repository.ResourceResult resource = repository.readResource(key,
                        item.thumbnailId, item.entryId, VaultObjectRef.Type.THUMBNAIL);
                jpeg = resource.plaintext;
                bitmap = VaultImageProcessor.decodeForDisplay(jpeg,
                        VaultImageProcessor.MAX_THUMBNAIL_BYTES, 256);
                Bitmap decoded = bitmap;
                runOnUiThread(() -> {
                    Object tag = target.getTag();
                    if (unlocked && item.entryId.equals(tag)) {
                        androidx.core.widget.ImageViewCompat.setImageTintList(target, null);
                        PasswordAdapter.applyThumbnailStyle(target);
                        target.setImageBitmap(decoded);
                        if (resource.recoveredPrevious) {
                            notifyPreviousResourceRecovered();
                        }
                    } else {
                        decoded.recycle();
                    }
                });
            } catch (IOException | GeneralSecurityException | IllegalArgumentException exception) {
                Log.w(IMAGE_LOG, "thumbnail load failed: "
                        + exception.getClass().getSimpleName());
                if (bitmap != null) {
                    bitmap.recycle();
                }
            } finally {
                Crypto.wipe(jpeg);
                Crypto.wipe(key);
            }
        });
    }

    private void showFileDetails(VaultItem item) {
        String message = getString(R.string.file_details_message, item.contentType,
                android.text.format.Formatter.formatShortFileSize(this, item.attachmentSize));
        new MaterialAlertDialogBuilder(this)
                .setTitle(item.title)
                .setMessage(message)
                .setNeutralButton(R.string.action_export, (dialog, which) -> {
                    pendingFileExport = item;
                    awaitingResult = true;
                    exportFileLauncher.launch(safeFileName(item.title));
                })
                .setNegativeButton(R.string.action_delete, (dialog, which) -> {
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.remove(item);
                    saveData(new VaultData(items));
                })
                .setPositiveButton(R.string.action_preview_file, (dialog, which) ->
                        previewAttachment(item))
                .show();
    }

    private void previewAttachment(VaultItem item) {
        if (sessionDek == null) {
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        awaitingResult = true;
        showProgressDialog(R.string.progress_preview_title, R.string.progress_preview_message);
        ioExecutor.execute(() -> {
            byte[] plaintext = null;
            File previewFile = null;
            try {
                VaultV3Repository.ResourceResult resource = repository.readResource(key,
                        item.attachmentId, item.entryId, VaultObjectRef.Type.FILE);
                plaintext = resource.plaintext;
                File directory = new File(getCacheDir(), "preview");
                if (!directory.exists() && !directory.mkdirs()) {
                    throw new IOException("Cannot create preview directory");
                }
                previewFile = File.createTempFile("attachment-",
                        previewFileSuffix(item), directory);
                try (java.io.FileOutputStream output =
                             new java.io.FileOutputStream(previewFile)) {
                    output.write(plaintext);
                    output.flush();
                }
                File readyFile = previewFile;
                previewFile = null;
                runOnUiThread(() -> {
                    hideProgressDialog();
                    launchAttachmentPreview(item, readyFile,
                            previewMimeType(item), resource.recoveredPrevious);
                });
            } catch (IOException | GeneralSecurityException | IllegalArgumentException exception) {
                Log.e(IMAGE_LOG, "file preview failed: "
                        + exception.getClass().getSimpleName());
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    toast(R.string.err_file);
                });
            } finally {
                Crypto.wipe(plaintext);
                Crypto.wipe(key);
                if (previewFile != null && !previewFile.delete()) {
                    Log.w(IMAGE_LOG, "could not remove incomplete file preview");
                }
            }
        });
    }

    private void launchAttachmentPreview(VaultItem item, File file, String mimeType,
                                         boolean recoveredPrevious) {
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", file);
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, mimeType);
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            view.setClipData(ClipData.newUri(getContentResolver(), item.title, uri));
            pendingPreviewFile = file;
            pendingPreviewRecoveredPrevious = recoveredPrevious;
            awaitingResult = true;
            startActivity(Intent.createChooser(view, getString(R.string.action_preview_file)));
        } catch (ActivityNotFoundException exception) {
            Log.w(IMAGE_LOG, "no installed app can preview " + mimeType);
            pendingPreviewFile = null;
            if (!file.delete()) {
                Log.w(IMAGE_LOG, "could not remove unavailable file preview");
            }
            pendingPreviewRecoveredPrevious = false;
            awaitingResult = false;
            toast(R.string.err_file_preview_unavailable);
        } catch (IllegalArgumentException | SecurityException exception) {
            Log.e(IMAGE_LOG, "could not launch file preview: "
                    + exception.getClass().getSimpleName());
            pendingPreviewFile = null;
            if (!file.delete()) {
                Log.w(IMAGE_LOG, "could not remove failed file preview");
            }
            pendingPreviewRecoveredPrevious = false;
            awaitingResult = false;
            toast(R.string.err_file);
        }
    }

    private void cleanupPendingPreview() {
        File file = pendingPreviewFile;
        pendingPreviewFile = null;
        if (file.exists() && !file.delete()) {
            Log.w(IMAGE_LOG, "could not remove temporary file preview");
        }
    }

    private static String previewMimeType(VaultItem item) {
        String mimeType = validMimeType(item.contentType);
        if (!"application/octet-stream".equals(mimeType)) {
            return mimeType;
        }
        String extension = fileExtension(item.title);
        String inferred = extension.isEmpty() ? null
                : MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return inferred == null ? mimeType : inferred;
    }

    private static String previewFileSuffix(VaultItem item) {
        String extension = fileExtension(item.title);
        if (extension.isEmpty()) {
            String mimeExtension = MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(previewMimeType(item));
            if (mimeExtension != null && mimeExtension.length() <= 16) {
                extension = fileExtension("file." + mimeExtension);
            }
        }
        return extension.isEmpty() ? ".tmp" : "." + extension;
    }

    private static String fileExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            return "";
        }
        String extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (extension.length() > 16) {
            return "";
        }
        for (int i = 0; i < extension.length(); i++) {
            char character = extension.charAt(i);
            if (!(character >= 'a' && character <= 'z')
                    && !(character >= '0' && character <= '9')) {
                return "";
            }
        }
        return extension;
    }

    private void exportAttachment(Uri uri, VaultItem item) {
        if (sessionDek == null) {
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        awaitingResult = true;
        showProgressDialog(R.string.progress_export_title, R.string.progress_export_message);
        ioExecutor.execute(() -> {
            byte[] plaintext = null;
            try {
                VaultV3Repository.ResourceResult resource = repository.readResource(key,
                        item.attachmentId, item.entryId, VaultObjectRef.Type.FILE);
                plaintext = resource.plaintext;
                try (java.io.OutputStream output =
                             getContentResolver().openOutputStream(uri, "wt")) {
                    if (output == null) {
                        throw new IOException("Selected export location is unavailable");
                    }
                    output.write(plaintext);
                    output.flush();
                }
                int message = resource.recoveredPrevious
                        ? R.string.msg_recovered_previous_resource : R.string.msg_file_exported;
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    scheduleAutoLock();
                    toast(message);
                    if (resource.recoveredPrevious) {
                        notifyPreviousResourceRecovered();
                    }
                });
            } catch (IOException | GeneralSecurityException exception) {
                runOnUiThread(() -> {
                    hideProgressDialog();
                    awaitingResult = false;
                    scheduleAutoLock();
                    toast(R.string.err_file);
                });
            } finally {
                Crypto.wipe(plaintext);
                Crypto.wipe(key);
            }
        });
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String name = cursor.getString(index);
                    if (name != null && !name.trim().isEmpty()) {
                        return name;
                    }
                }
            }
        }
        String segment = uri.getLastPathSegment();
        return segment == null || segment.trim().isEmpty()
                ? getString(R.string.item_file_kind) : segment;
    }

    private static String validMimeType(String mimeType) {
        if (mimeType == null || mimeType.length() > VaultObjectRef.MAX_CONTENT_TYPE_LENGTH
                || !mimeType.contains("/")
                || mimeType.contains(" ") || mimeType.contains("\n")) {
            return "application/octet-stream";
        }
        for (int i = 0; i < mimeType.length(); i++) {
            char value = mimeType.charAt(i);
            if (!(value >= 'a' && value <= 'z') && !(value >= 'A' && value <= 'Z')
                    && !(value >= '0' && value <= '9') && value != '/' && value != '-'
                    && value != '+' && value != '.' && value != '_') {
                return "application/octet-stream";
            }
        }
        return mimeType;
    }

    private static String safeFileName(String value) {
        String name = value == null ? "" : value.trim();
        if (name.isEmpty()) {
            return "attachment";
        }
        return name.replace('/', '_').replace('\\', '_');
    }

    private static String newObjectId() {
        byte[] id = VaultObjectIds.randomId();
        try {
            return VaultObjectIds.toHex(id);
        } finally {
            Crypto.wipe(id);
        }
    }

    private void notifyPreviousResourceRecovered() {
        if (!sessionRecoveredPrevious) {
            sessionRecoveredPrevious = true;
            Session.setRecoveredPrevious(true);
            showRecoveredPreviousDialog();
        }
    }

    private static void clearPending(List<PendingVaultAsset> pending) {
        for (PendingVaultAsset asset : pending) {
            asset.clear();
            Crypto.wipe(asset.objectId);
            Crypto.wipe(asset.ownerEntryId);
        }
    }

    private void confirmDelete(VaultItem item) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_confirm_title)
                .setMessage(getString(R.string.delete_confirm_message,
                        item.title.isEmpty() ? "—" : item.title))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (d, w) -> {
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.remove(item);
                    saveData(new VaultData(items));
                })
                .show();
    }

    private void showEntryDialog(VaultItem prefill, VaultItem replaceTarget) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_entry, null);
        TextInputEditText title = view.findViewById(R.id.editTitle);
        TextInputEditText username = view.findViewById(R.id.editUsername);
        TextInputEditText password = view.findViewById(R.id.editPassword);
        TextInputEditText url = view.findViewById(R.id.editUrl);
        TextInputEditText appPackage = view.findViewById(R.id.editAppPackage);
        com.google.android.material.textfield.TextInputLayout appPackageLayout =
                view.findViewById(R.id.inputAppPackage);
        TextInputEditText notes = view.findViewById(R.id.editNotes);
        TextInputEditText folder = view.findViewById(R.id.editFolder);
        TextInputEditText tags = view.findViewById(R.id.editTags);
        TextInputEditText totp = view.findViewById(R.id.editTotp);
        com.google.android.material.materialswitch.MaterialSwitch favorite =
                view.findViewById(R.id.switchFavorite);
        if (prefill != null) {
            title.setText(prefill.title);
            username.setText(prefill.username);
            password.setText(prefill.password);
            url.setText(prefill.url);
            if (!prefill.appPackageName.isEmpty()) {
                appPackage.setText(prefill.appPackageName);
                appPackageLayout.setVisibility(View.VISIBLE);
            }
            notes.setText(prefill.notes);
            folder.setText(prefill.folder);
            tags.setText(prefill.tags);
            totp.setText(prefill.totpSecret);
            favorite.setChecked(prefill.favorite);
        }
        view.findViewById(R.id.btnGeneratePassword).setOnClickListener(v ->
                showGenerator(password::setText));

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(replaceTarget == null ? R.string.entry_new : R.string.entry_edit)
                .setView(view)
                // Wider than the default dialog so the form fields have more room.
                .setBackgroundInsetStart(Math.round(8 * getResources().getDisplayMetrics().density))
                .setBackgroundInsetEnd(Math.round(8 * getResources().getDisplayMetrics().density))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    VaultItem edited;
                    if (replaceTarget == null) {
                        edited = new VaultItem(str(title), str(username), str(password),
                                str(url), str(notes), str(tags), str(folder), str(totp),
                                favorite.isChecked(), prefill == null
                                ? "" : prefill.appPackageName);
                    } else {
                        String newPassword = str(password);
                        List<String> passwordHistory = replaceTarget.passwordHistoryAfterChange(
                                newPassword, true, VaultItem.MAX_PASSWORD_HISTORY_ENTRIES);
                        edited = new VaultItem(replaceTarget.entryId, str(title), str(username),
                                newPassword, str(url), str(notes), str(tags), str(folder),
                                str(totp), favorite.isChecked(), VaultItem.TYPE_LOGIN,
                                null, null, "", 0, Collections.emptyList(), passwordHistory,
                                replaceTarget.appPackageName);
                    }
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    if (replaceTarget != null) {
                        items.remove(replaceTarget);
                    }
                    items.add(edited);
                    saveData(new VaultData(items));
                });
        if (replaceTarget != null) {
            builder.setNeutralButton(R.string.action_delete, (d, w) -> {
                List<VaultItem> items = new ArrayList<>(currentData.items);
                items.remove(replaceTarget);
                saveData(new VaultData(items));
            });
        }
        builder.show();
    }

    // endregion

    // region Generator

    private void showGenerator(java.util.function.Consumer<String> onUse) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_generator, null);
        TextView output = view.findViewById(R.id.generatedPassword);
        TextView lengthValue = view.findViewById(R.id.lengthValue);
        Slider slider = view.findViewById(R.id.sliderLength);
        MaterialSwitch upper = view.findViewById(R.id.switchUpper);
        MaterialSwitch lower = view.findViewById(R.id.switchLower);
        MaterialSwitch digits = view.findViewById(R.id.switchDigits);
        MaterialSwitch symbols = view.findViewById(R.id.switchSymbols);

        Runnable regenerate = () -> {
            int length = (int) slider.getValue();
            lengthValue.setText(String.valueOf(length));
            output.setText(generatePassword(length, upper.isChecked(), lower.isChecked(),
                    digits.isChecked(), symbols.isChecked()));
        };
        slider.addOnChangeListener((s, value, fromUser) -> regenerate.run());
        upper.setOnCheckedChangeListener((b, c) -> regenerate.run());
        lower.setOnCheckedChangeListener((b, c) -> regenerate.run());
        digits.setOnCheckedChangeListener((b, c) -> regenerate.run());
        symbols.setOnCheckedChangeListener((b, c) -> regenerate.run());
        view.findViewById(R.id.btnRegenerate).setOnClickListener(v -> regenerate.run());
        view.findViewById(R.id.btnCopyGenerated).setOnClickListener(v ->
                copyToClipboard(getString(R.string.generator_title), output.getText().toString()));
        regenerate.run();

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.generator_title)
                .setView(view);
        if (onUse != null) {
            builder.setPositiveButton(R.string.action_use,
                    (d, w) -> onUse.accept(output.getText().toString()));
            builder.setNegativeButton(R.string.action_cancel, null);
        } else {
            builder.setPositiveButton(R.string.action_close, null);
        }
        builder.show();
    }

    private String generatePassword(int length, boolean upper, boolean lower,
                                    boolean digits, boolean symbols) {
        StringBuilder alphabet = new StringBuilder();
        if (upper) {
            alphabet.append("ABCDEFGHJKLMNPQRSTUVWXYZ");
        }
        if (lower) {
            alphabet.append("abcdefghijkmnopqrstuvwxyz");
        }
        if (digits) {
            alphabet.append("23456789");
        }
        if (symbols) {
            alphabet.append("!@#$%^&*-_=+?");
        }
        if (alphabet.length() == 0) {
            alphabet.append("abcdefghijkmnopqrstuvwxyz");
        }
        SecureRandom random = new SecureRandom();
        StringBuilder password = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            password.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return password.toString();
    }

    // endregion

    // region Settings / recovery / change PIN

    private void showSettings() {
        boolean linked = repository.hasRemote();
        Intent intent = new Intent(this, SettingsActivity.class)
                .putExtra(SettingsActivity.EXTRA_REMOTE_LINKED, linked)
                .putExtra(SettingsActivity.EXTRA_REMOTE_STATUS, linked
                        ? getString(R.string.remote_status_linked, repository.remoteLabel())
                        : getString(R.string.remote_status_none));
        awaitingResult = true;
        settingsLauncher.launch(intent);
    }

    private void handleSettingsAction(String action) {
        if (action == null) {
            Log.w(IMAGE_LOG, "Settings activity returned no action");
            return;
        }
        switch (action) {
            case SettingsActivity.ACTION_SHOW_RECOVERY:
                showRecoveryQrDialog();
                break;
            case SettingsActivity.ACTION_SHOW_PASSPHRASE_QR:
                requestPassphraseForQr();
                break;
            case SettingsActivity.ACTION_CHANGE_PIN:
                showChangePin();
                break;
            case SettingsActivity.ACTION_LOCK:
                lock();
                break;
            case SettingsActivity.ACTION_PRIVACY:
                showPrivacyDialog();
                break;
            case SettingsActivity.ACTION_TUTORIAL:
                showTutorial();
                break;
            case SettingsActivity.ACTION_LINK_REMOTE:
                awaitingResult = true;
                linkRemoteLauncher.launch(getString(R.string.vault_default_filename));
                break;
            case SettingsActivity.ACTION_BACKUP:
                awaitingResult = true;
                backupLauncher.launch(getString(R.string.vault_default_filename));
                break;
            case SettingsActivity.ACTION_IMPORT_BACKUP:
                showRecoveryImport();
                break;
            case SettingsActivity.ACTION_SYNC_NOW:
                syncNow();
                break;
            case SettingsActivity.ACTION_SYNC_FROM_BACKUP:
                confirmSyncFromBackup();
                break;
            case SettingsActivity.ACTION_UNLINK_REMOTE:
                repository.unlinkRemote();
                AppSettings.setSyncBackupOnOpen(this, false);
                break;
            case SettingsActivity.ACTION_DELETE_VAULT:
                confirmDeleteLocalVault();
                break;
            default:
                Log.w(IMAGE_LOG, "Unknown settings action: " + action);
                break;
        }
    }

    private void showPrivacyDialog() {
        SpannableString message = new SpannableString(getString(R.string.privacy_policy_text)
                + "\n\n" + getString(R.string.privacy_policy_url));
        Linkify.addLinks(message, Linkify.WEB_URLS);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_privacy)
                .setMessage(message)
                .setPositiveButton(R.string.action_close, null)
                .create();
        dialog.setOnShowListener(ignored -> {
            TextView messageView = dialog.findViewById(android.R.id.message);
            if (messageView != null) {
                messageView.setMovementMethod(LinkMovementMethod.getInstance());
            }
        });
        dialog.show();
    }

    private void showTutorial() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_help, null);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_tutorial)
                .setView(view)
                .setPositiveButton(R.string.action_close, null)
                .create();
        view.findViewById(R.id.helpAdd).setOnClickListener(v -> showAddChooser());
        view.findViewById(R.id.helpImages).setOnClickListener(v -> showImageSourceChooser());
        view.findViewById(R.id.helpGenerator).setOnClickListener(v -> showGenerator(null));
        view.findViewById(R.id.helpSettings).setOnClickListener(v -> {
            dialog.dismiss();
            showSettings();
        });
        view.findViewById(R.id.helpAutofillSettings).setOnClickListener(v -> {
            dialog.dismiss();
            launchAutofillSetup();
        });
        view.findViewById(R.id.helpRecoveryQr).setOnClickListener(v -> showRecoveryQrDialog());
        view.findViewById(R.id.helpRecovery).setOnClickListener(v -> {
            dialog.dismiss();
            showRecoveryImport();
        });
        dialog.show();
    }

    private void confirmDeleteLocalVault() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_vault_title)
                .setMessage(R.string.delete_vault_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete, (dialog, which) -> {
                    awaitingResult = true;
                    showProgressDialog(R.string.progress_delete_title,
                            R.string.progress_delete_message);
                    try {
                        ioExecutor.execute(() -> {
                            try {
                                repository.deleteLocalVault();
                                deleteCacheContents();
                                runOnUiThread(() -> {
                                    hideProgressDialog();
                                    awaitingResult = false;
                                    CredentialProviderSession.clearAll();
                                    clearSession();
                                    showFirstRun();
                                });
                            } catch (IOException | GeneralSecurityException exception) {
                                Log.e(RECOVERY_LOG, "local vault deletion failed", exception);
                                runOnUiThread(() -> {
                                    hideProgressDialog();
                                    awaitingResult = false;
                                    toast(R.string.err_save);
                                });
                            }
                        });
                    } catch (java.util.concurrent.RejectedExecutionException exception) {
                        hideProgressDialog();
                        awaitingResult = false;
                        Log.e(RECOVERY_LOG, "local vault deletion could not be scheduled",
                                exception);
                        toast(R.string.err_save);
                    }
                })
                .show();
    }

    private void deleteCacheContents() {
        File[] files = getCacheDir().listFiles();
        if (files != null) {
            for (File file : files) {
                deleteRecursively(file);
            }
        }
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        file.delete();
    }

    private void showChangePin() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_change_pin, null);
        TextInputEditText oldPin = view.findViewById(R.id.editOldPin);
        TextInputEditText newPin = view.findViewById(R.id.editNewPin);
        TextInputEditText confirmNewPin = view.findViewById(R.id.editConfirmNewPin);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.change_pin_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_change, (d, w) -> {
                    char[] oldValue = text(oldPin);
                    char[] newValue = text(newPin);
                    char[] confirmValue = text(confirmNewPin);
                    if (!PinPolicy.isValid(oldValue) || !PinPolicy.isValid(newValue)
                            || !PinPolicy.isValid(confirmValue)
                            || !Arrays.equals(newValue, confirmValue)) {
                        clear(oldValue);
                        clear(newValue);
                        clear(confirmValue);
                        toast(R.string.err_pin_mismatch);
                        return;
                    }
                    clear(confirmValue);
                    if (repository.copyRecoverySecret() != null) {
                        performTruePinChange(oldValue, newValue);
                    } else {
                        authenticateForTruePinChange(oldValue, newValue);
                    }
                })
                .show();
    }

    private void authenticateForTruePinChange(char[] oldValue, char[] newValue) {
        try {
            Cipher cipher = repository.prepareRecoveryQrCipher();
            Executor executor = this::runOnUiThread;
            awaitingResult = true;
            DeviceAuthenticationPrompt.builder(this,
                    getString(R.string.change_pin_title),
                    getString(R.string.app_tagline))
                    .build()
                    .authenticate(new BiometricPrompt.CryptoObject(cipher),
                            new CancellationSignal(), executor,
                            new BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(
                                        BiometricPrompt.AuthenticationResult result) {
                                    awaitingResult = false;
                                    try {
                                        RecoveryQrPayload payload = repository.openRecoveryQr(
                                                result.getCryptoObject().getCipher());
                                        Crypto.wipe(payload.qrSecret);
                                        performTruePinChange(oldValue, newValue);
                                    } catch (GeneralSecurityException | IOException exception) {
                                        clear(oldValue);
                                        clear(newValue);
                                        toast(R.string.err_change_pin);
                                    }
                                }

                                @Override
                                public void onAuthenticationError(int errorCode,
                                                                  CharSequence errString) {
                                    awaitingResult = false;
                                    clear(oldValue);
                                    clear(newValue);
                                }
                            });
        } catch (GeneralSecurityException | IOException exception) {
            clear(oldValue);
            clear(newValue);
            toast(R.string.err_biometric);
        }
    }

    private void performTruePinChange(char[] oldValue, char[] newValue) {
        char[] sessionPin = newValue.clone();
        byte[] qrSecret = repository.copyRecoverySecret();
        awaitingResult = true;
        showProgressDialog(R.string.progress_pin_title, R.string.progress_pin_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    repository.changeTruePin(oldValue, newValue);
                    char[] confirmedPin = sessionPin.clone();
                    byte[] confirmedQr = qrSecret == null ? null : qrSecret.clone();
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        clear(sessionTruePin);
                        sessionTruePin = confirmedPin.clone();
                        Session.set(sessionTruePin, currentData, deviceAuthenticatedSession,
                                sessionDek);
                        Session.setRecoverySecret(confirmedQr);
                        Session.setRecoveredPrevious(sessionRecoveredPrevious);
                        awaitingResult = false;
                        toast(R.string.msg_pin_changed);
                        clear(confirmedPin);
                        Crypto.wipe(confirmedQr);
                        autoBackupAfterSave();
                    });
                } catch (GeneralSecurityException | IOException | IllegalArgumentException exception) {
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_change_pin);
                    });
                } finally {
                    clear(oldValue);
                    clear(newValue);
                    clear(sessionPin);
                    Crypto.wipe(qrSecret);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            clear(oldValue);
            clear(newValue);
            clear(sessionPin);
            Crypto.wipe(qrSecret);
            Log.e(RECOVERY_LOG, "PIN change could not be scheduled", exception);
            toast(R.string.err_change_pin);
        }
    }

    private void showRecoveryQrDialog() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_qr_title)
                .setItems(new CharSequence[]{getString(R.string.recovery_qr_show_current),
                                getString(R.string.recovery_qr_rotate)},
                        (dialog, which) -> {
                            if (which == 0) {
                                authenticateForRecoveryQr();
                            } else {
                                requestRecoveryQrRotation();
                            }
                        })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void requestRecoveryQrRotation() {
        byte[] currentSecret = repository.copyRecoverySecret();
        boolean available = currentSecret != null;
        Crypto.wipe(currentSecret);
        if (available) {
            showRecoveryQrRotationDialog();
        } else {
            authenticateForRecoveryQrRotation();
        }
    }

    private void authenticateForRecoveryQrRotation() {
        try {
            Cipher cipher = repository.prepareRecoveryQrCipher();
            Executor executor = this::runOnUiThread;
            awaitingResult = true;
            DeviceAuthenticationPrompt.builder(this,
                    getString(R.string.recovery_qr_rotate_title),
                    getString(R.string.app_tagline))
                    .build()
                    .authenticate(new BiometricPrompt.CryptoObject(cipher),
                            new CancellationSignal(), executor,
                            new BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(
                                        BiometricPrompt.AuthenticationResult result) {
                                    awaitingResult = false;
                                    try {
                                        RecoveryQrPayload payload = repository.openRecoveryQr(
                                                result.getCryptoObject().getCipher());
                                        Session.setRecoverySecret(payload.qrSecret);
                                        Crypto.wipe(payload.qrSecret);
                                        showRecoveryQrRotationDialog();
                                    } catch (GeneralSecurityException | IOException exception) {
                                        Log.e(RECOVERY_LOG,
                                                "Could not authenticate for recovery-code rotation",
                                                exception);
                                        toast(R.string.err_recovery_create);
                                    }
                                }

                                @Override
                                public void onAuthenticationError(int errorCode,
                                                                  CharSequence errString) {
                                    awaitingResult = false;
                                }
                            });
        } catch (GeneralSecurityException | IOException exception) {
            Log.e(RECOVERY_LOG, "Could not prepare recovery-code rotation", exception);
            toast(R.string.err_recovery_create);
        }
    }

    private void showRecoveryQrRotationDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_recovery_qr_rotate, null);
        TextInputEditText passphraseField = view.findViewById(R.id.editCurrentPin);
        com.google.android.material.textfield.TextInputLayout passphraseLayout =
                view.findViewById(R.id.tilCurrentPin);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_qr_rotate_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.recovery_qr_rotate, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(
                androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            char[] passphrase = text(passphraseField);
            if (!PinPolicy.isValid(passphrase)) {
                clear(passphrase);
                passphraseLayout.setError(getString(R.string.err_recovery_passphrase_policy));
                passphraseField.requestFocus();
                return;
            }
            passphraseField.setText(null);
            dialog.dismiss();
            rotateRecoveryQr(passphrase);
        }));
        dialog.show();
    }

    private void rotateRecoveryQr(char[] passphrase) {
        awaitingResult = true;
        showProgressDialog(R.string.progress_recovery_rotate_title,
                R.string.progress_recovery_rotate_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    RecoveryQrPayload payload = repository.rotateRecoverySecret(passphrase);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        Session.setRecoverySecret(payload.qrSecret);
                        try {
                            displayRecoveryQr(payload);
                            toast(R.string.msg_recovery_rotated);
                        } catch (IOException | com.google.zxing.WriterException exception) {
                            Log.e(RECOVERY_LOG, "New recovery code could not be displayed",
                                    exception);
                            toast(R.string.err_recovery_create);
                        } finally {
                            Crypto.wipe(payload.qrSecret);
                        }
                        autoBackupAfterSave();
                    });
                } catch (GeneralSecurityException | IOException exception) {
                    Log.e(RECOVERY_LOG, "Recovery-code rotation failed", exception);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_recovery_create);
                    });
                } finally {
                    clear(passphrase);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            clear(passphrase);
            hideProgressDialog();
            awaitingResult = false;
            Log.e(RECOVERY_LOG, "Recovery-code rotation could not be scheduled", exception);
            toast(R.string.err_recovery_create);
        }
    }

    private void showInitialRecoveryQrDialog() {
        try {
            RecoveryQrPayload payload = repository.createRecoveryPayload();
            displayRecoveryQr(payload);
        } catch (GeneralSecurityException | java.io.IOException
                 | com.google.zxing.WriterException exception) {
            authenticateForRecoveryQr();
        }
    }

    private void displayRecoveryQr(RecoveryQrPayload payload)
            throws IOException, com.google.zxing.WriterException {
        Session.setRecoverySecret(payload.qrSecret);
        String encoded = payload.toQrString();
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_recovery_qr, null);
        ImageView qr = view.findViewById(R.id.qrImage);
        Bitmap bitmap = encodeQrBitmap(encoded, 640);
        qr.setImageBitmap(bitmap);
        view.findViewById(R.id.btnCopyPayload).setOnClickListener(v ->
                copyToClipboard(getString(R.string.recovery_qr_title), encoded));
        view.findViewById(R.id.btnShareQr).setOnClickListener(v ->
                shareQrAsJpg(encoded, "recovery-qr"));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_qr_title)
                .setView(view)
                .setPositiveButton(R.string.action_close, null)
                .show();
    }

    private void authenticateForRecoveryQr() {
        try {
            Cipher cipher = repository.prepareRecoveryQrCipher();
            Executor executor = this::runOnUiThread;
            awaitingResult = true;
            DeviceAuthenticationPrompt.builder(this,
                    getString(R.string.recovery_qr_title),
                    getString(R.string.app_tagline))
                    .build()
                    .authenticate(new BiometricPrompt.CryptoObject(cipher),
                            new CancellationSignal(), executor,
                            new BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(
                                        BiometricPrompt.AuthenticationResult result) {
                                    awaitingResult = false;
                                    try {
                                        displayRecoveryQr(repository.openRecoveryQr(
                                                result.getCryptoObject().getCipher()));
                                    } catch (GeneralSecurityException | IOException
                                             | com.google.zxing.WriterException exception) {
                                        toast(R.string.err_recovery_create);
                                    }
                                }

                                @Override
                                public void onAuthenticationError(int errorCode,
                                                                  CharSequence errString) {
                                    awaitingResult = false;
                                }
                            });
        } catch (GeneralSecurityException | IOException exception) {
            toast(R.string.err_recovery_create);
        }
    }

    private void requestPassphraseForQr() {
        byte[] recoverySecret = repository.copyRecoverySecret();
        boolean recoverySecretAvailable = recoverySecret != null;
        Crypto.wipe(recoverySecret);
        if (!recoverySecretAvailable) {
            authenticateForPassphraseQr();
        } else if (sessionTruePin != null) {
            showPassphraseQrDialog(sessionTruePin);
        } else {
            showPassphraseQrInput();
        }
    }

    private void authenticateForPassphraseQr() {
        try {
            Cipher cipher = repository.prepareRecoveryQrCipher();
            Executor executor = this::runOnUiThread;
            awaitingResult = true;
            DeviceAuthenticationPrompt.builder(this,
                    getString(R.string.passphrase_qr_title),
                    getString(R.string.app_tagline))
                    .build()
                    .authenticate(new BiometricPrompt.CryptoObject(cipher),
                            new CancellationSignal(), executor,
                            new BiometricPrompt.AuthenticationCallback() {
                                @Override
                                public void onAuthenticationSucceeded(
                                        BiometricPrompt.AuthenticationResult result) {
                                    awaitingResult = false;
                                    RecoveryQrPayload recovery = null;
                                    try {
                                        recovery = repository.openRecoveryQr(
                                                result.getCryptoObject().getCipher());
                                        Session.setRecoverySecret(recovery.qrSecret);
                                    } catch (GeneralSecurityException | IOException exception) {
                                        Log.w(RECOVERY_LOG, "Could not unlock local recovery QR ("
                                                + exception.getClass().getSimpleName() + ")");
                                        toast(R.string.err_recovery_create);
                                        return;
                                    } finally {
                                        if (recovery != null) {
                                            Crypto.wipe(recovery.qrSecret);
                                        }
                                    }
                                    if (sessionTruePin != null) {
                                        showPassphraseQrDialog(sessionTruePin);
                                    } else {
                                        showPassphraseQrInput();
                                    }
                                }

                                @Override
                                public void onAuthenticationError(int errorCode,
                                                                  CharSequence errString) {
                                    awaitingResult = false;
                                }
                            });
        } catch (GeneralSecurityException | IOException exception) {
            awaitingResult = false;
            Log.w(RECOVERY_LOG, "Could not prepare passphrase QR authentication ("
                    + exception.getClass().getSimpleName() + ")");
            toast(R.string.err_recovery_create);
        }
    }

    private void showPassphraseQrInput() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_passphrase, null);
        TextInputEditText field = view.findViewById(R.id.editPassphrase);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.passphrase_qr_title)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_show, (dialog, which) -> {
                    char[] passphrase = text(field);
                    try {
                        if (!PinPolicy.isValid(passphrase)) {
                            toast(R.string.err_unlock);
                        } else {
                            showPassphraseQrDialog(passphrase);
                        }
                    } finally {
                        clear(passphrase);
                    }
                })
                .show();
    }

    private void showPassphraseQrDialog(char[] passphrase) {
        char[] candidate = passphrase.clone();
        awaitingResult = true;
        showProgressDialog(R.string.progress_qr_title, R.string.progress_qr_message);
        try {
            ioExecutor.execute(() -> {
                PassphraseQrPayload payload = null;
                try {
                    payload = repository.createPassphraseQrPayload(candidate);
                    String encoded = payload.toQrString();
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        displayPassphraseQr(encoded);
                    });
                } catch (VaultV3Repository.PassphraseQrMismatchException exception) {
                    Log.w(RECOVERY_LOG,
                            "Passphrase QR refused because the supplied passphrase mismatched");
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_passphrase_qr_mismatch);
                    });
                } catch (GeneralSecurityException | IOException | IllegalArgumentException exception) {
                    Log.w(RECOVERY_LOG, "Passphrase QR creation failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_recovery_create);
                    });
                } finally {
                    clear(candidate);
                    if (payload != null) {
                        clear(payload.passphrase);
                        Crypto.wipe(payload.vaultId);
                        Crypto.wipe(payload.checksum);
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            clear(candidate);
            hideProgressDialog();
            awaitingResult = false;
            toast(R.string.err_recovery_create);
        }
    }

    private void displayPassphraseQr(String encoded) {
        try {
            View view = LayoutInflater.from(this).inflate(R.layout.dialog_passphrase_qr, null);
            ImageView qr = view.findViewById(R.id.passphraseQrImage);
            qr.setImageBitmap(encodeQrBitmap(encoded, 640));
            view.findViewById(R.id.btnSharePassphraseQr).setOnClickListener(v ->
                    shareQrAsJpg(encoded, "passphrase-qr"));
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.passphrase_qr_title)
                    .setView(view)
                    .setPositiveButton(R.string.action_close, null)
                    .show();
        } catch (com.google.zxing.WriterException exception) {
            Log.w(RECOVERY_LOG, "Could not render verified passphrase QR");
            toast(R.string.err_recovery_create);
        }
    }

    private void shareQrAsJpg(String encoded, String name)
            throws RuntimeException {
        try {
            File directory = new File(getCacheDir(), "shared");
            if (!directory.exists() && !directory.mkdirs()) {
                throw new IOException("Cannot create QR share directory");
            }
            File file = new File(directory, name + "-" + System.currentTimeMillis() + ".jpg");
            Bitmap bitmap = encodeQrBitmap(encoded, 1200);
            try (java.io.FileOutputStream output = new java.io.FileOutputStream(file)) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output)) {
                    throw new IOException("Cannot encode QR JPG");
                }
            } finally {
                bitmap.recycle();
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("image/jpeg");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, getString(R.string.action_share_jpg)));
            new Handler(Looper.getMainLooper()).postDelayed(
                    () -> { if (file.exists()) file.delete(); }, 10 * 60 * 1000L);
        } catch (IOException | com.google.zxing.WriterException exception) {
            toast(R.string.err_recovery_create);
        }
    }

    /**
     * Encodes QR with a four-module quiet zone and medium error correction. The quiet zone
     * is critical when scanning a QR displayed on another screen: without it, camera
     * autofocus and the QR detector can merge the code into the surrounding UI.
     */
    private static Bitmap encodeQrBitmap(String value, int size)
            throws com.google.zxing.WriterException {
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 4);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        return new BarcodeEncoder().encodeBitmap(value, BarcodeFormat.QR_CODE,
                size, size, hints);
    }

    private void showRecoveryImport() {
        if (!ensureDeviceCredentialConfigured()) {
            return;
        }
        selectedRecoveryVaultUri = null;
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_recovery, null);
        recoveryPayloadField = view.findViewById(R.id.editPayload);
        recoveryPinField = view.findViewById(R.id.editPin);
        recoveryFileStatus = view.findViewById(R.id.fileStatus);
        com.google.android.material.textfield.TextInputLayout recoveryPinLayout =
                view.findViewById(R.id.tilPin);
        recoveryPinField.addTextChangedListener(new SimpleWatcher(value ->
                recoveryPinLayout.setError(null)));
        view.findViewById(R.id.btnScan).setOnClickListener(v -> {
            scanningPassphraseQr = false;
            awaitingResult = true;
            new IntentIntegrator(this)
                    .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                    .setCaptureActivity(PortraitCaptureActivity.class)
                    .setOrientationLocked(true)
                    .setPrompt(getString(R.string.action_scan))
                    .setBeepEnabled(false)
                    .initiateScan();
        });
        view.findViewById(R.id.btnScanPassphrase).setOnClickListener(v -> {
            scanningPassphraseQr = true;
            awaitingResult = true;
            new IntentIntegrator(this)
                    .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                    .setCaptureActivity(PortraitCaptureActivity.class)
                    .setOrientationLocked(true)
                    .setPrompt(getString(R.string.action_scan_passphrase))
                    .setBeepEnabled(false)
                    .initiateScan();
        });
        view.findViewById(R.id.btnPickFile).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            awaitingResult = true;
            startActivityForResult(intent, REQUEST_VAULT_FILE);
        });
        androidx.appcompat.app.AlertDialog recoveryDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.recovery_title)
                .setView(view)
                .setCancelable(false)
                .setNegativeButton(R.string.action_close, (d, w) -> {
                    selectedRecoveryVaultUri = null;
                    recoveryPayloadField.setText("");
                    recoveryPinField.setText("");
                })
                .setPositiveButton(R.string.action_recover, null)
                .create();
        recoveryDialog.setCancelable(false);
        recoveryDialog.setCanceledOnTouchOutside(false);
        recoveryDialog.setOnShowListener(ignored -> {
            if (recoveryDialog.getWindow() != null) {
                recoveryDialog.getWindow().setSoftInputMode(
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            recoveryDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                    .setOnClickListener(button -> {
                        if (selectedRecoveryVaultUri == null) {
                            toast(R.string.err_pick_file);
                            return;
                        }
                        char[] pin = text(recoveryPinField);
                        if (!PinPolicy.isValid(pin)) {
                            Log.w(RECOVERY_LOG, "Recovery passphrase rejected by local policy");
                            clear(pin);
                            recoveryPinLayout.setError(
                                    getString(R.string.err_recovery_passphrase_policy));
                            recoveryPinField.requestFocus();
                            return;
                        }
                        final RecoveryQrPayload recovery;
                        try {
                            recovery = RecoveryQrPayload.fromQrString(
                                    str(recoveryPayloadField));
                        } catch (IOException | IllegalArgumentException exception) {
                            Log.w(RECOVERY_LOG, "Recovery QR could not be parsed");
                            clear(pin);
                            toast(R.string.err_recovery);
                            return;
                        }
                        Uri backup = selectedRecoveryVaultUri;
                        Log.i(RECOVERY_LOG, "Recovery form accepted; starting local import");
                        selectedRecoveryVaultUri = null;
                        recoveryPayloadField.setText("");
                        recoveryPinField.setText("");
                        recoveryDialog.dismiss();
                        awaitingResult = true;
                        CredentialProviderSession.clearAll();
                        clearSession();
                        showUnlock();
                        showProgressDialog(R.string.progress_recovery_title,
                                R.string.progress_recovery_message);
                        try {
                            ioExecutor.execute(() -> {
                                try {
                                    repository.importCopy(backup, recovery, pin);
                                    runOnUiThread(() -> {
                                        hideProgressDialog();
                                        clearSession();
                                        byte[] qrSecret = repository.copyRecoverySecret();
                                        Session.setRecoverySecret(qrSecret);
                                        Crypto.wipe(qrSecret);
                                        awaitingResult = false;
                                        showUnlock();
                                        toast(R.string.msg_imported_backup);
                                    });
                                } catch (GeneralSecurityException | IOException
                                         | IllegalArgumentException | SecurityException exception) {
                                    Log.e(RECOVERY_LOG, "backup recovery failed: "
                                            + exception.getClass().getSimpleName());
                                    String reason = recoveryFailureMessage(exception);
                                    runOnUiThread(() -> {
                                        hideProgressDialog();
                                        awaitingResult = false;
                                        showBackupError(getString(R.string.err_recovery), reason);
                                    });
                                } finally {
                                    Crypto.wipe(recovery.qrSecret);
                                    clear(pin);
                                }
                            });
                        } catch (java.util.concurrent.RejectedExecutionException exception) {
                            hideProgressDialog();
                            Crypto.wipe(recovery.qrSecret);
                            clear(pin);
                            awaitingResult = false;
                            showBackupError(getString(R.string.err_recovery),
                                    getString(R.string.err_recovery));
                        }
                    });
        });
        recoveryDialog.show();
    }

    private String recoveryFailureMessage(Exception exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof javax.crypto.BadPaddingException) {
                return getString(R.string.err_recovery_decryption);
            }
            String message = cause.getMessage();
            if (message != null) {
                String normalized = message.toUpperCase(Locale.ROOT);
                if (normalized.contains("BAD_ENCRYPTION")
                        || normalized.contains("BAD_DECRYPT")
                        || normalized.contains("BAD_PADDING")) {
                    return getString(R.string.err_recovery_decryption);
                }
            }
        }
        return exception.getMessage() == null ? getString(R.string.err_recovery)
                : exception.getMessage();
    }

    // endregion

    // region Persistence helpers

    private void saveData(VaultData data) {
        saveData(data, Collections.emptyList());
    }

    private void saveData(VaultData data, List<PendingVaultAsset> pending) {
        if (sessionRecoveredPrevious) {
            clearPending(pending);
            importSavePending = false;
            toast(R.string.err_recovered_read_only);
            return;
        }
        if (saveInProgress) {
            clearPending(pending);
            importSavePending = false;
            toast(R.string.err_save);
            return;
        }
        boolean imageAdded = countImages(data) > countImages(currentData);
        boolean fileAdded = countFiles(data) > countFiles(currentData);
        boolean documentAdded = countDocuments(data) > countDocuments(currentData);
        Log.d(IMAGE_LOG, "saveData imageEntries=" + countImages(data)
                + ", deviceAuthenticated=" + deviceAuthenticatedSession
                + ", sessionActive=" + Session.isActive());
        saveInProgress = true;
        awaitingResult = true;
        if (deviceAuthenticatedSession) {
            authenticateDeviceForSave(data, pending, imageAdded, fileAdded, documentAdded);
        } else if (sessionTruePin == null || !PinPolicy.isValid(sessionTruePin)) {
            saveInProgress = false;
            awaitingResult = false;
            importSavePending = false;
            clearPending(pending);
            toast(R.string.err_unlock);
            lock();
        } else {
            showProgressDialog(R.string.progress_save_title, R.string.progress_save_message);
            char[] pin = sessionTruePin.clone();
            try {
                ioExecutor.execute(() -> {
                    try {
                        repository.updateWithTruePin(pin, data, pending);
                        runOnUiThread(() ->
                                finishSave(data, imageAdded, fileAdded, documentAdded));
                    } catch (VaultSizeLimitException exception) {
                        Log.e(IMAGE_LOG, "vault size limit reached");
                        runOnUiThread(() -> failSave(R.string.err_vault_full));
                    } catch (GeneralSecurityException | IOException
                             | IllegalArgumentException exception) {
                        Log.e(IMAGE_LOG, "vault update failed: "
                                + exception.getClass().getSimpleName());
                        runOnUiThread(() -> failSave(R.string.err_save));
                    } finally {
                        clear(pin);
                        clearPending(pending);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException exception) {
                hideProgressDialog();
                clear(pin);
                clearPending(pending);
                saveInProgress = false;
                awaitingResult = false;
                importSavePending = false;
                toast(R.string.err_save);
            }
        }
    }

    private void finishSave(VaultData data, boolean imageAdded, boolean fileAdded,
                            boolean documentAdded) {
        hideProgressDialog();
        currentData = data;
        Session.updateData(currentData);
        renderList();
        saveInProgress = false;
        awaitingResult = false;
        scheduleOrphanCollection();
        autoBackupAfterSave();
        if (imageAdded) {
            toast(R.string.msg_image_saved);
        } else if (fileAdded) {
            toast(R.string.msg_file_saved);
        } else if (documentAdded) {
            toast(R.string.msg_document_saved);
        } else if (importSavePending) {
            importSavePending = false;
            toast(R.string.msg_import_saved);
        }
    }

    private void failSave(@StringRes int message) {
        hideProgressDialog();
        saveInProgress = false;
        awaitingResult = false;
        importSavePending = false;
        toast(message);
    }

    private void authenticateDeviceForSave(VaultData data, List<PendingVaultAsset> pending,
                                           boolean imageAdded, boolean fileAdded,
                                           boolean documentAdded) {
        try {
            Log.d(IMAGE_LOG, "preparing device authentication for vault save");
            Cipher cipher = repository.prepareDeviceAuthCipher();
            Executor executor = this::runOnUiThread;
            BiometricPrompt prompt = DeviceAuthenticationPrompt.builder(this,
                    getString(R.string.action_save), getString(R.string.app_tagline)).build();
            prompt.authenticate(new BiometricPrompt.CryptoObject(cipher),
                    new CancellationSignal(), executor,
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            showProgressDialog(R.string.progress_save_title,
                                    R.string.progress_save_message);
                            try {
                                ioExecutor.execute(() -> {
                                    try {
                                        repository.updateWithDeviceAuth(
                                                result.getCryptoObject().getCipher(), data,
                                                pending);
                                        runOnUiThread(() -> finishSave(
                                                data, imageAdded, fileAdded, documentAdded));
                                    } catch (VaultSizeLimitException exception) {
                                        Log.e(IMAGE_LOG, "vault size limit reached");
                                        runOnUiThread(() -> failSave(R.string.err_vault_full));
                                    } catch (GeneralSecurityException | IOException
                                             | IllegalArgumentException exception) {
                                        Log.e(IMAGE_LOG, "device-auth vault update failed: "
                                                + exception.getClass().getSimpleName());
                                        runOnUiThread(() -> failSave(R.string.err_save));
                                    } finally {
                                        clearPending(pending);
                                    }
                                });
                            } catch (java.util.concurrent.RejectedExecutionException exception) {
                                hideProgressDialog();
                                clearPending(pending);
                                saveInProgress = false;
                                awaitingResult = false;
                                importSavePending = false;
                                Log.w(IMAGE_LOG, "device-auth save executor is unavailable");
                                toast(R.string.err_save);
                            }
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            Log.w(IMAGE_LOG, "device-auth save authorization error code=" + errorCode);
                            clearPending(pending);
                            saveInProgress = false;
                            awaitingResult = false;
                            importSavePending = false;
                        }
                    });
        } catch (GeneralSecurityException | IOException exception) {
            clearPending(pending);
            saveInProgress = false;
            awaitingResult = false;
            importSavePending = false;
            Log.e(IMAGE_LOG, "device-auth save setup failed: "
                    + exception.getClass().getSimpleName());
            toast(R.string.err_biometric);
        }
    }

    private static int countFiles(VaultData data) {
        int count = 0;
        for (VaultItem item : data.items) {
            if (item.isFile()) {
                count++;
            }
        }
        return count;
    }

    private static int countDocuments(VaultData data) {
        int count = 0;
        for (VaultItem item : data.items) {
            if (item.isDocument()) {
                count++;
            }
        }
        return count;
    }

    /**
     * If an automatic backup target is configured, writes a fresh encrypted copy after
     * every database update. The operational vault stays local; only a ciphertext copy is
     * pushed to the chosen location.
     */
    private void autoBackupAfterSave() {
        if (!repository.hasRemote()) {
            return;
        }
        if (sessionDek == null) {
            showBackupError(getString(R.string.msg_saved_local_sync_failed),
                    getString(R.string.err_unlock));
            return;
        }
        byte[] key = sessionDek.clone();
        awaitingResult = true;
        showProgressDialog(R.string.progress_backup_title, R.string.progress_backup_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    repository.pushRemote(key);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        scheduleAutoLock();
                        toast(R.string.msg_synced);
                    });
                } catch (IOException | GeneralSecurityException | RuntimeException exception) {
                    String reason = exception.getMessage();
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        scheduleAutoLock();
                        showBackupError(getString(R.string.msg_saved_local_sync_failed), reason);
                    });
                } finally {
                    Crypto.wipe(key);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            Crypto.wipe(key);
            hideProgressDialog();
            awaitingResult = false;
            scheduleAutoLock();
            Log.e(RECOVERY_LOG, "automatic backup could not be scheduled", exception);
            showBackupError(getString(R.string.msg_saved_local_sync_failed),
                    exception.getMessage());
        }
    }

    private void checkRemoteBackupOnOpen() {
        if (remoteSyncStarted || !unlocked || sessionRecoveredPrevious
                || !AppSettings.syncBackupOnOpen(this) || !repository.hasRemote()
                || sessionDek == null) {
            return;
        }
        remoteSyncStarted = true;
        syncFromBackup(null);
    }

    private void confirmSyncFromBackup() {
        if (sessionRecoveredPrevious) {
            toast(R.string.err_recovered_read_only);
            return;
        }
        if (!unlocked || sessionDek == null || !repository.hasRemote()) {
            showBackupError(getString(R.string.err_sync), getString(R.string.err_unlock));
            return;
        }
        byte[] key = sessionDek.clone();
        remoteSyncInProgress = true;
        awaitingResult = true;
        inactivityHandler.removeCallbacks(lockRunnable);
        showProgressDialog(R.string.progress_sync_title, R.string.progress_sync_details);
        try {
            ioExecutor.execute(() -> {
                try {
                    VaultV3Repository.RemoteBackupInfo info = repository.remoteBackupInfo(key);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        remoteSyncInProgress = false;
                        awaitingResult = false;
                        scheduleAutoLock();
                        if (!unlocked || sessionDek == null || isFinishing() || isDestroyed()) {
                            return;
                        }
                        String date = info.lastModified == null
                                ? getString(R.string.backup_info_unknown)
                                : android.text.format.DateFormat.getDateFormat(this)
                                        .format(new Date(info.lastModified)) + " "
                                        + android.text.format.DateFormat.getTimeFormat(this)
                                        .format(new Date(info.lastModified));
                        String size = info.size == null
                                ? getString(R.string.backup_info_unknown)
                                : getString(R.string.backup_info_bytes, info.size);
                        new MaterialAlertDialogBuilder(this)
                                .setTitle(R.string.settings_sync_from_backup)
                                .setMessage(getString(R.string.confirm_sync_from_backup, date, size))
                                .setNegativeButton(R.string.action_cancel, null)
                                .setPositiveButton(R.string.action_sync_from_backup,
                                        (dialog, which) -> syncFromBackup(info))
                                .show();
                    });
                } catch (IOException | GeneralSecurityException | IllegalArgumentException
                         | SecurityException exception) {
                    Log.e(RECOVERY_LOG, "backup details could not be read", exception);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        remoteSyncInProgress = false;
                        awaitingResult = false;
                        scheduleAutoLock();
                        if (!isFinishing() && !isDestroyed()) {
                            showBackupError(getString(R.string.err_sync), exception.getMessage());
                        }
                    });
                } finally {
                    Crypto.wipe(key);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            Crypto.wipe(key);
            hideProgressDialog();
            remoteSyncInProgress = false;
            awaitingResult = false;
            scheduleAutoLock();
            Log.e(RECOVERY_LOG, "backup details could not be scheduled", exception);
            showBackupError(getString(R.string.err_sync), exception.getMessage());
        }
    }

    private void syncFromBackup(VaultV3Repository.RemoteBackupInfo confirmed) {
        if (!unlocked || sessionDek == null || sessionRecoveredPrevious) {
            toast(sessionRecoveredPrevious ? R.string.err_recovered_read_only : R.string.err_unlock);
            return;
        }
        remoteSyncInProgress = true;
        inactivityHandler.removeCallbacks(lockRunnable);
        byte[] key = sessionDek.clone();
        VaultData snapshot = currentData;
        awaitingResult = true;
        showProgressDialog(R.string.progress_sync_title, R.string.progress_sync_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    VaultV3Repository.RemoteSyncResult result =
                            confirmed == null ? repository.syncRemoteIfNewer(key, snapshot)
                                    : repository.forceSyncRemote(key, snapshot, confirmed);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        remoteSyncInProgress = false;
                        awaitingResult = false;
                        scheduleAutoLock();
                        if (result.localChanged) {
                            currentData = result.data;
                            Session.updateData(currentData);
                            renderList();
                            scheduleOrphanCollection();
                        }
                        if (result.remoteWriteFailure != null) {
                            showBackupError(getString(R.string.err_sync),
                                    result.remoteWriteFailure.getMessage());
                        } else if (confirmed != null) {
                            toast(R.string.msg_remote_sync_complete);
                        } else if (result.localChanged) {
                            toast(R.string.msg_remote_sync_merged);
                        }
                    });
                } catch (IOException | GeneralSecurityException | IllegalArgumentException
                         | SecurityException exception) {
                    Log.e(RECOVERY_LOG, "automatic backup synchronization failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        remoteSyncInProgress = false;
                        awaitingResult = false;
                        scheduleAutoLock();
                        showBackupError(getString(R.string.err_sync), exception.getMessage());
                    });
                } finally {
                    Crypto.wipe(key);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            Crypto.wipe(key);
            hideProgressDialog();
            remoteSyncInProgress = false;
            awaitingResult = false;
            scheduleAutoLock();
            Log.e(RECOVERY_LOG, "automatic backup synchronization could not be scheduled",
                    exception);
            showBackupError(getString(R.string.err_sync), exception.getMessage());
        }
    }

    private void scheduleOrphanCollection() {
        if (sessionDek == null) {
            return;
        }
        byte[] key = sessionDek.clone();
        ioExecutor.execute(() -> {
            try {
                int removed = repository.collectOrphans(key);
                if (removed > 0) {
                    Log.i(IMAGE_LOG, "removed unreachable VLT3 objects=" + removed);
                }
            } catch (IOException | GeneralSecurityException exception) {
                Log.w(IMAGE_LOG, "VLT3 orphan collection failed: "
                        + exception.getClass().getSimpleName());
            } finally {
                Crypto.wipe(key);
            }
        });
    }

    // endregion

    // region Image container

    private void addToSelectedCategory() {
        switch (selectedCategory) {
            case CATEGORY_PASSWORDS:
                showEntryDialog(null, null);
                break;
            case CATEGORY_FILES_IMAGES:
                pickVaultFile();
                break;
            case CATEGORY_DOCUMENTS:
                requestDocumentScan();
                break;
            case CATEGORY_EMERGENCY_PASSWORDS:
                showEmergencyPasswordGroupDialog();
                break;
            default:
                showAddChooser();
        }
    }

    private void pickVaultFile() {
        if (awaitingResult || saveInProgress) {
            toast(R.string.err_save);
            return;
        }
        awaitingResult = true;
        pickFileLauncher.launch(new String[]{"*/*"});
    }

    private void showEmergencyPasswordGroupDialog() {
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_emergency_group, null);
        TextInputEditText title = view.findViewById(R.id.editEmergencyGroupTitle);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.emergency_group_new)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    VaultItem group = VaultItem.emergencyPasswordGroup(
                            str(title).trim(), Collections.emptyList());
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.add(group);
                    saveData(new VaultData(items));
                })
                .show();
    }

    private void showAddChooser() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_add_chooser, null);
        LinearLayout actions = content.findViewById(R.id.addChooserActions);
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        dialog.setContentView(content);
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);

        int[] titles = {
                R.string.add_manual,
                R.string.add_image_container,
                R.string.add_file,
                R.string.add_document,
                R.string.add_emergency_password_group
        };
        int[] icons = {
                R.drawable.ic_key,
                R.drawable.ic_image,
                R.drawable.ic_folder,
                R.drawable.ic_note,
                R.drawable.ic_shield
        };
        for (int index = 0; index < titles.length; index++) {
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_list_menu_action, actions, false);
            ((ImageView) row.findViewById(R.id.menuIcon)).setImageResource(icons[index]);
            ((TextView) row.findViewById(R.id.menuTitle)).setText(titles[index]);
            int option = index;
            row.setOnClickListener(view -> {
                dialog.dismiss();
                if (option == 0) {
                    showEntryDialog(null, null);
                } else if (option == 1) {
                    showImageSourceChooser();
                } else if (option == 2) {
                    pickVaultFile();
                } else if (option == 3) {
                    requestDocumentScan();
                } else {
                    showEmergencyPasswordGroupDialog();
                }
            });
            actions.addView(row);
        }
        dialog.show();
    }

    private void showImageSourceChooser() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.add_image_container)
                .setItems(new String[]{getString(R.string.ocr_camera),
                        getString(R.string.ocr_gallery)}, (dialog, which) -> {
                    if (which == 0) {
                        requestContainerCamera();
                    } else {
                        awaitingResult = true;
                        sImageFlowActive = true;
                        containerPickImageLauncher.launch("image/*");
                    }
                })
                .show();
    }

    private void requestContainerCamera() {
        awaitingResult = true;
        sImageFlowActive = true;
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchContainerCamera();
        } else {
            containerCameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void launchContainerCamera() {
        try {
            File directory = new File(getCacheDir(), "images");
            if (!directory.exists() && !directory.mkdirs()) {
                throw new java.io.IOException("Cannot create capture directory");
            }
            File photo = new File(directory, "capture-" + System.currentTimeMillis() + ".jpg");
            pendingContainerPhotoUri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", photo);
            awaitingResult = true;
            containerTakePhotoLauncher.launch(pendingContainerPhotoUri);
        } catch (java.io.IOException | IllegalArgumentException exception) {
            sImageFlowActive = false;
            awaitingResult = false;
            toast(R.string.err_image);
        }
    }

    private void launchImageCrop(Uri source) {
        Log.d(IMAGE_LOG, "launchImageCrop scheme=" + (source == null ? "null" : source.getScheme()));
        Intent intent = new Intent(this, ImageCropActivity.class);
        intent.putExtra(ImageCropActivity.EXTRA_IMAGE_URI, source);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        awaitingResult = true;
        sImageFlowActive = true;
        imageCropLauncher.launch(intent);
    }

    private void addCroppedImage(Uri uri) {
        Log.d(IMAGE_LOG, "addCroppedImage started, uriPresent=" + (uri != null));
        awaitingResult = true;
        showProgressDialog(R.string.progress_file_title, R.string.progress_file_message);
        try {
            ioExecutor.execute(() -> {
                byte[] bytes = null;
                byte[] thumbnail = null;
                try (java.io.InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) {
                        throw new IOException("Image is unavailable");
                    }
                    bytes = readLimited(input, VaultImageProcessor.MAX_IMAGE_BYTES);
                    Log.d(IMAGE_LOG, "cropped JPG read bytes=" + bytes.length);
                    thumbnail = VaultImageProcessor.createThumbnail(bytes);
                    byte[] acceptedJpeg = bytes;
                    byte[] acceptedThumbnail = thumbnail;
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        requestImageName(acceptedJpeg, acceptedThumbnail);
                    });
                    bytes = null;
                    thumbnail = null;
                } catch (IOException | IllegalArgumentException exception) {
                    Log.e(IMAGE_LOG, "cropped image read failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        toast(R.string.err_image);
                        awaitingResult = false;
                    });
                } finally {
                    Crypto.wipe(bytes);
                    Crypto.wipe(thumbnail);
                    try {
                        if (uri != null && getPackageName().concat(".fileprovider")
                                .equals(uri.getAuthority())) {
                            getContentResolver().delete(uri, null, null);
                        }
                    } catch (RuntimeException ignored) {
                        // The FileProvider owns the temporary file; cleanup is best effort.
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            Log.e(IMAGE_LOG, "cropped image processing could not be scheduled", exception);
            toast(R.string.err_image);
        }
    }

    private void requestImageName(byte[] jpeg, byte[] thumbnail) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_image_name, null);
        TextInputEditText name = view.findViewById(R.id.editImageName);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.add_image_container)
                .setView(view)
                .setNegativeButton(R.string.action_cancel, (dialog, which) -> {
                    Crypto.wipe(jpeg);
                    Crypto.wipe(thumbnail);
                    awaitingResult = false;
                })
                .setPositiveButton(R.string.action_save, (dialog, which) -> {
                    String title = str(name).trim();
                    if (title.isEmpty()) {
                        title = "Obraz";
                    }
                    String imageId = newObjectId();
                    String thumbnailId = newObjectId();
                    VaultItem item = VaultItem.imageReference(title, imageId, thumbnailId,
                            jpeg.length);
                    List<PendingVaultAsset> pending = Arrays.asList(
                            new PendingVaultAsset(imageId, item.entryId,
                                    VaultObjectRef.Type.IMAGE, "image/jpeg", jpeg),
                            new PendingVaultAsset(thumbnailId, item.entryId,
                                    VaultObjectRef.Type.THUMBNAIL, "image/jpeg", thumbnail));
                    List<VaultItem> items = new ArrayList<>(currentData.items);
                    items.add(item);
                    Crypto.wipe(jpeg);
                    Crypto.wipe(thumbnail);
                    saveData(new VaultData(items), pending);
                })
                .show();
    }

    private void addSelectedFile(Uri uri) {
        awaitingResult = true;
        showProgressDialog(R.string.progress_file_title, R.string.progress_file_message);
        try {
            ioExecutor.execute(() -> {
                byte[] contents = null;
                try {
                long declaredSize = declaredFileSize(uri);
                if (declaredSize > MAX_FILE_ATTACHMENT_BYTES) {
                    throw new VaultSizeLimitException("File exceeds attachment limit");
                }

                try (java.io.InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) {
                        throw new IOException("Selected file is unavailable");
                    }
                    contents = readLimited(input, MAX_FILE_ATTACHMENT_BYTES);
                }
                String title = displayName(uri);
                String contentType = validMimeType(getContentResolver().getType(uri));
                byte[] objectId = VaultObjectIds.randomId();
                String id = VaultObjectIds.toHex(objectId);
                Crypto.wipe(objectId);
                VaultItem item = VaultItem.fileReference(title, id, contentType,
                        contents.length);
                PendingVaultAsset pending = new PendingVaultAsset(id, item.entryId,
                        VaultObjectRef.Type.FILE, contentType, contents);
                List<VaultItem> items = new ArrayList<>(currentData.items);
                items.add(item);
                Crypto.wipe(contents);
                contents = null;
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        saveData(new VaultData(items), Collections.singletonList(pending));
                    });
                } catch (VaultSizeLimitException exception) {
                    Log.e(IMAGE_LOG, "file exceeds VLT3 attachment limit");
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        toast(R.string.err_file_size);
                    });
                } catch (IOException | IllegalArgumentException exception) {
                    Log.e(IMAGE_LOG, "file attachment failed: "
                            + exception.getClass().getSimpleName());
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        toast(R.string.err_file);
                        awaitingResult = false;
                    });
                } finally {
                    Crypto.wipe(contents);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            hideProgressDialog();
            awaitingResult = false;
            Log.e(IMAGE_LOG, "file attachment could not be scheduled", exception);
            toast(R.string.err_file);
        }
    }

    private long declaredFileSize(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                    return cursor.getLong(sizeColumn);
                }
            }
        } catch (IllegalArgumentException | UnsupportedOperationException exception) {
            Log.d(IMAGE_LOG, "provider does not expose file size metadata");
        }
        return -1;
    }

    private static int countImages(VaultData data) {
        int count = 0;
        for (VaultItem item : data.items) {
            if (item.isImage()) {
                count++;
            }
        }
        return count;
    }

    /** Opens the interactive OCR review screen where the user marks the fields to import. */
    private void launchOcrReview(Uri image) {
        Intent intent = new Intent(this, OcrReviewActivity.class);
        intent.putExtra(OcrReviewActivity.EXTRA_IMAGE_URI, image);
        intent.setData(image);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        awaitingResult = true;
        ocrReviewLauncher.launch(intent);
    }

    private void clearOcrCache() {
        pendingPhotoUri = null;
        File directory = new File(getCacheDir(), "ocr");
        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    // endregion

    // region External backup copy

    private void finishBackupWrite() {
        hideProgressDialog();
        awaitingResult = false;
        scheduleAutoLock();
    }

    /** Sets (or replaces) the automatic backup target and writes the first copy. */
    private void linkRemote(Uri uri) {
        if (sessionDek == null) {
            Log.w(RECOVERY_LOG, "backup link skipped: session key is unavailable");
            finishBackupWrite();
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        showProgressDialog(R.string.progress_backup_title, R.string.progress_backup_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    repository.linkRemote(uri, key);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        finishBackupWrite();
                        toast(R.string.msg_remote_linked);
                    });
                } catch (java.io.IOException | GeneralSecurityException exception) {
                    Log.e(RECOVERY_LOG, "backup link failed", exception);
                    String reason = exception.getMessage();
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        finishBackupWrite();
                        showBackupError(getString(R.string.err_remote_link), reason);
                    });
                } finally {
                    Crypto.wipe(key);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            Crypto.wipe(key);
            Log.e(RECOVERY_LOG, "backup link could not be scheduled", exception);
            hideProgressDialog();
            finishBackupWrite();
            showBackupError(getString(R.string.err_remote_link), exception.getMessage());
        }
    }

    /** Writes a one-off encrypted backup copy to any chosen location. */
    private void exportBackup(Uri uri) {
        if (sessionDek == null) {
            Log.w(RECOVERY_LOG, "backup export skipped: session key is unavailable");
            finishBackupWrite();
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        showProgressDialog(R.string.progress_backup_title, R.string.progress_backup_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    repository.exportCopy(uri, key);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        finishBackupWrite();
                        toast(R.string.msg_backup_done);
                    });
                } catch (java.io.IOException | GeneralSecurityException exception) {
                    Log.e(RECOVERY_LOG, "backup export failed", exception);
                    String reason = exception.getMessage();
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        finishBackupWrite();
                        showBackupError(getString(R.string.err_backup), reason);
                    });
                } finally {
                    Crypto.wipe(key);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            Crypto.wipe(key);
            Log.e(RECOVERY_LOG, "backup export could not be scheduled", exception);
            hideProgressDialog();
            finishBackupWrite();
            showBackupError(getString(R.string.err_backup), exception.getMessage());
        }
    }

    /** Immediately refreshes the copy at the configured automatic backup target. */
    private void syncNow() {
        if (sessionDek == null) {
            toast(R.string.err_unlock);
            return;
        }
        byte[] key = sessionDek.clone();
        awaitingResult = true;
        showProgressDialog(R.string.progress_backup_title, R.string.progress_backup_message);
        try {
            ioExecutor.execute(() -> {
                try {
                    repository.pushRemote(key);
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        scheduleAutoLock();
                        toast(R.string.msg_synced);
                    });
                } catch (IOException | GeneralSecurityException exception) {
                    String reason = exception.getMessage();
                    runOnUiThread(() -> {
                        hideProgressDialog();
                        awaitingResult = false;
                        scheduleAutoLock();
                        showBackupError(getString(R.string.err_sync), reason);
                    });
                } finally {
                    Crypto.wipe(key);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            Crypto.wipe(key);
            hideProgressDialog();
            awaitingResult = false;
            scheduleAutoLock();
            Log.e(RECOVERY_LOG, "manual backup sync could not be scheduled", exception);
            showBackupError(getString(R.string.err_sync), exception.getMessage());
        }
    }

    private void showBackupError(String title, String reason) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(reason == null ? getString(R.string.err_backup) : reason)
                .setPositiveButton(R.string.action_close, null)
                .show();
    }

    // endregion

    // region Clipboard

    private void copyToClipboard(CharSequence label, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return;
        }
        ClipData clip = ClipData.newPlainText(label, value);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        clipboard.setPrimaryClip(clip);
        toast(R.string.msg_copied);
        clipboardHandler.removeCallbacksAndMessages(null);
        clipboardHandler.postDelayed(() -> clearClipboard(clipboard), CLIPBOARD_TIMEOUT_MS);
    }

    private void clearClipboard(ClipboardManager clipboard) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip();
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
            }
        } catch (SecurityException ignored) {
            // Clearing may fail if we are no longer the foreground app; not security-critical.
        }
    }

    // endregion

    // region Misc helpers

    /**
     * Sets a screen layout and applies system-bar/cutout insets as padding on the content
     * root, so toolbars never slide under the status bar and buttons never hide behind the
     * navigation bar (edge-to-edge is enabled by default on modern Android).
     */
    private void setScreen(int layoutRes) {
        setContentView(layoutRes);
        final View content = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(content);
    }

    private void lock() {
        clearSession();
        repository.clearInMemorySecrets();
        showUnlock();
    }

    private void showFatalError(String message) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(android.R.string.dialog_alert_title)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(R.string.action_close, (d, w) -> finish())
                .show();
    }

    private void toast(@StringRes int message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private void clearSession() {
        if (sessionTruePin != null) {
            clear(sessionTruePin);
        }
        sessionTruePin = null;
        Crypto.wipe(sessionDek);
        sessionDek = null;
        Session.clear();
        deviceAuthenticatedSession = false;
        unlocked = false;
        currentData = VaultData.empty();
        clipboardHandler.removeCallbacksAndMessages(null);
        inactivityHandler.removeCallbacks(lockRunnable);
    }

    private static String mask(String value) {
        int length = Math.max(8, Math.min(value.length(), 16));
        char[] dots = new char[length];
        Arrays.fill(dots, '\u2022');
        return new String(dots);
    }

    private static char[] text(TextView field) {
        CharSequence value = field.getText();
        return value == null ? new char[0] : value.toString().toCharArray();
    }

    private static String str(TextView field) {
        CharSequence value = field.getText();
        return value == null ? "" : value.toString();
    }

    private static void clear(char[] value) {
        if (value != null) {
            Arrays.fill(value, '\0');
        }
    }

    private static byte[] readLimited(java.io.InputStream input, int maximum) throws java.io.IOException {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (read > maximum - total) {
                throw new VaultSizeLimitException("Input exceeds configured size limit");
            }
            output.write(buffer, 0, read);
            total += read;
        }
        return output.toByteArray();
    }

    // endregion

    /** Minimal TextWatcher that only reports the final text. */
    private static final class SimpleWatcher implements TextWatcher {
        interface Callback {
            void onText(String value);
        }

        private final Callback callback;

        SimpleWatcher(Callback callback) {
            this.callback = callback;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            callback.onText(TextUtils.isEmpty(s) ? "" : s.toString());
        }
    }
}
