package com.watch5.voicedialer;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.sun.jna.Pointer;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {

    private static final String TAG = "Watch5VoiceDialer";
    private static final int SAMPLE_RATE = 16000;
    private static final int REQ_PERMISSIONS = 1001;

    // Process-wide cached VoxNexus-MNN recognizer & contacts (zero background daemon)
    private static final Object INIT_LOCK = new Object();
    private static final ExecutorService sMnnExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MnnEngineThread");
        t.setDaemon(true);
        return t;
    });
    private static volatile SherpaMnnLib sMnnLib;
    private static volatile Pointer sCachedRecognizer;
    private static volatile List<DialCommandParser.ContactEntry> sCachedContacts = Collections.emptyList();
    private static volatile String sInitError = null;
    private static volatile CountDownLatch sInitLatch = null;
    private static volatile boolean sInitStarted = false;

    private WatchRingView watchRing;
    private View centerBlock;
    private TextView tvRouteBadge;
    private TextView tvStatus;
    private TextView tvTranscript;
    private TextView tvTarget;
    private ScrollView navListScroll;
    private LinearLayout navListContainer;
    private Button btnAction;
    private Button btnCancel;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean isRecording = new AtomicBoolean(false);
    private final AtomicBoolean isDestroyed = new AtomicBoolean(false);

    private AudioRecord audioRecord;
    private Thread recordThread;
    private DialCommandParser.ParseResult pendingTarget;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        watchRing = findViewById(R.id.watchRing);
        centerBlock = findViewById(R.id.centerBlock);
        tvRouteBadge = findViewById(R.id.tvRouteBadge);
        tvStatus = findViewById(R.id.tvStatus);
        tvTranscript = findViewById(R.id.tvTranscript);
        tvTarget = findViewById(R.id.tvTarget);
        navListScroll = findViewById(R.id.navListScroll);
        navListContainer = findViewById(R.id.navListContainer);
        btnAction = findViewById(R.id.btnAction);
        btnCancel = findViewById(R.id.btnCancel);

        // Smooth fade-in on open
        centerBlock.setAlpha(0f);
        centerBlock.setTranslationY(10f);
        centerBlock.animate().alpha(1f).translationY(0f).setDuration(300).start();

        btnAction.setOnClickListener(v -> {
            if (pendingTarget != null && !pendingTarget.blockedEmergency) {
                executeCallNow(pendingTarget.phoneNumber);
            } else if (isRecording.get()) {
                isRecording.set(false);
            } else {
                startListening();
            }
        });

        btnCancel.setOnClickListener(v -> startListening());

        if (hasAllPermissions()) {
            // Instant-listen: kick off model loading in background AND start mic recording immediately!
            ensureEngineLoadingAsync(getApplicationContext());
            startListening();
        } else {
            requestMissingPermissions();
        }
    }

    private boolean hasAllPermissions() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMissingPermissions() {
        List<String> needed = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CALL_PHONE);
        }
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_CONTACTS);
        }
        if (!needed.isEmpty()) {
            tvStatus.setText("请授予录音/拨号/通讯录权限");
            requestPermissions(needed.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            if (hasAllPermissions()) {
                ensureEngineLoadingAsync(getApplicationContext());
                startListening();
            } else {
                tvStatus.setText("缺少必要权限");
                tvTranscript.setText("需要录音、拨号与通讯录权限");
                btnAction.setText("重试");
                btnAction.setOnClickListener(v -> requestMissingPermissions());
            }
        }
    }

    private static void ensureEngineLoadingAsync(final Context appCtx) {
        synchronized (INIT_LOCK) {
            if (sCachedRecognizer != null) {
                return;
            }
            if (sInitStarted && sInitLatch != null) {
                return;
            }
            sInitStarted = true;
            sInitError = null;
            final CountDownLatch latch = new CountDownLatch(1);
            sInitLatch = latch;

            sMnnExecutor.execute(() -> {
                long t0 = System.currentTimeMillis();
                try {
                    // 0. Instant local contacts cache (~50ms) so zero CPU is stolen from MNN model load!
                    List<DialCommandParser.ContactEntry> cached = DialCommandParser.loadContactsFromCache(appCtx);
                    if (!cached.isEmpty()) {
                        sCachedContacts = cached;
                    }
                    long tCache = System.currentTimeMillis() - t0;

                    // 1. Clean legacy dirs & copy VoxNexus 28M offline MNN model once to internal storage
                    deleteDirQuietly(new File(appCtx.getFilesDir(), "paraformer_v1"));
                    deleteDirQuietly(new File(appCtx.getFilesDir(), "paraformer_mnn_v1"));
                    deleteDirQuietly(new File(appCtx.getFilesDir(), "zipformer2_mnn_v1"));
                    deleteDirQuietly(new File(appCtx.getFilesDir(), "zipformer_ctc_v1"));
                    deleteDirQuietly(new File(appCtx.getFilesDir(), "vosk_cn_v1"));
                    File modelDir = new File(appCtx.getFilesDir(), "voxnexus_zh_28m_offline_v1");
                    if (!modelDir.exists()) {
                        modelDir.mkdirs();
                    }
                    File encFile = ensureAssetCopied(appCtx, "model/encoder.mnn",
                            new File(modelDir, "encoder.mnn"), 10_000_000L);
                    File decFile = ensureAssetCopied(appCtx, "model/decoder.mnn",
                            new File(modelDir, "decoder.mnn"), 1_000_000L);
                    File joiFile = ensureAssetCopied(appCtx, "model/joiner.mnn",
                            new File(modelDir, "joiner.mnn"), 500_000L);
                    File tokensFile = ensureAssetCopied(appCtx, "model/tokens.txt",
                            new File(modelDir, "tokens.txt"), 1_000L);
                    long tCopy = System.currentTimeMillis() - t0 - tCache;

                    // 2. Load VoxNexus-ASR-zh-28M-v1 full-context OfflineTransducer via VoxNexus-sherpa-mnn!
                    long tModel0 = System.currentTimeMillis();
                    SherpaMnnLib lib = SherpaMnnLib.load();
                    SherpaMnnLib.OfflineRecognizerConfig config = new SherpaMnnLib.OfflineRecognizerConfig();
                    config.feat_config.sample_rate = SAMPLE_RATE;
                    config.feat_config.feature_dim = 80;
                    config.model_config.transducer.encoder = encFile.getAbsolutePath();
                    config.model_config.transducer.decoder = decFile.getAbsolutePath();
                    config.model_config.transducer.joiner = joiFile.getAbsolutePath();
                    config.model_config.tokens = tokensFile.getAbsolutePath();
                    config.model_config.num_threads = 4;
                    config.model_config.debug = 0;
                    config.model_config.provider = "cpu";
                    config.model_config.model_type = "";
                    config.decoding_method = "modified_beam_search";
                    config.max_active_paths = 4;
                    config.blank_penalty = 0.6f;

                    Pointer rec = lib.SherpaMnnCreateOfflineRecognizer(config);
                    if (rec == null || Pointer.nativeValue(rec) == 0L) {
                        throw new RuntimeException("SherpaMnnCreateOfflineRecognizer returned null");
                    }
                    sMnnLib = lib;
                    sCachedRecognizer = rec;
                    long tModel = System.currentTimeMillis() - tModel0;
                    long total = System.currentTimeMillis() - t0;
                    Log.i(TAG, "VoxNexus-28M-Offline ready! total=" + total + "ms (cache=" + tCache
                            + "ms, copy=" + tCopy + "ms, modelLoad=" + tModel
                            + "ms, cachedContacts=" + sCachedContacts.size() + ")");

                    // 3. Refresh contacts from ContactsContract AFTER model is ready (no CPU contention!)
                    new Thread(() -> {
                        long tc0 = System.currentTimeMillis();
                        List<DialCommandParser.ContactEntry> fresh = DialCommandParser.loadContacts(appCtx);
                        if (!fresh.isEmpty()) {
                            sCachedContacts = fresh;
                            DialCommandParser.saveContactsToCache(appCtx, fresh);
                        }
                        Log.i(TAG, "Contacts refreshed post-init: " + (System.currentTimeMillis() - tc0)
                                + "ms, count=" + fresh.size());
                    }, "ContactsRefreshThread").start();
                } catch (Throwable e) {
                    Log.e(TAG, "Failed to init VoxNexus-28M-Offline", e);
                    sInitError = String.valueOf(e.getMessage());
                    synchronized (INIT_LOCK) {
                        sInitStarted = false;
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
    }

    private static File ensureAssetCopied(Context ctx, String assetPath, File dst, long minExpectedBytes) throws IOException {
        if (dst.exists() && dst.length() >= minExpectedBytes) {
            return dst;
        }
        File tmp = new File(dst.getParentFile(), dst.getName() + ".tmp");
        try (InputStream in = ctx.getAssets().open(assetPath);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[262144]; // 256KB buffer
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
        if (dst.exists()) {
            dst.delete();
        }
        if (!tmp.renameTo(dst)) {
            throw new IOException("Failed to rename " + tmp + " to " + dst);
        }
        return dst;
    }

    private static void deleteDirQuietly(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) {
                    deleteDirQuietly(f);
                } else {
                    f.delete();
                }
            }
        }
        dir.delete();
    }

    private void startListening() {
        if (isDestroyed.get()) {
            return;
        }
        stopRecordThread();

        // Refresh contacts quietly if recognizer is already warm
        if (sCachedRecognizer != null) {
            bgExecutor.execute(() -> {
                List<DialCommandParser.ContactEntry> fresh = DialCommandParser.loadContacts(getApplicationContext());
                if (!fresh.isEmpty()) {
                    sCachedContacts = fresh;
                    DialCommandParser.saveContactsToCache(getApplicationContext(), fresh);
                }
            });
        } else {
            ensureEngineLoadingAsync(getApplicationContext());
        }

        pendingTarget = null;
        watchRing.setMode(WatchRingView.Mode.LISTENING);
        updateRouteBadge("收音中", true);
        animateStatus("请直接说话", 0xFFFFFFFF);
        tvTranscript.setVisibility(View.VISIBLE);
        tvTranscript.setText("拨号 · 导航 · 米家 · 应用");
        tvTarget.setText("");
        tvTarget.setVisibility(View.GONE);
        navListScroll.setVisibility(View.GONE);
        navListContainer.removeAllViews();
        btnCancel.setVisibility(View.GONE);
        btnAction.setText("念完了");
        btnAction.setEnabled(true);
        btnAction.setAlpha(1.0f);

        int minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        int bufferSize = Math.max(minBuf * 4, SAMPLE_RATE * 2 * 4);

        try {
            audioRecord = new AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
            );
        } catch (SecurityException e) {
            tvStatus.setText("无录音权限");
            return;
        }

        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            tvStatus.setText("麦克风初始化失败");
            return;
        }

        isRecording.set(true);
        audioRecord.startRecording();
        recordThread = new Thread(this::recordAndDecodeLoop, "ParaformerRecordThread");
        recordThread.start();
    }

    private void recordAndDecodeLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        final int chunkSamples = 1600; // 100ms
        short[] shortBuf = new short[chunkSamples];
        List<short[]> recordedChunks = new ArrayList<>();
        int totalSamples = 0;

        boolean speechStarted = false;
        int speechMs = 0;
        int silentMs = 0;
        int elapsedMs = 0;
        double peakRms = 0;
        double minRms = Double.MAX_VALUE;
        int peakAbs = 0;

        try {
            while (isRecording.get() && !isDestroyed.get()) {
                AudioRecord ar = audioRecord;
                if (ar == null) {
                    break;
                }
                int read = ar.read(shortBuf, 0, chunkSamples);
                if (read <= 0) {
                    continue;
                }

                short[] copy = new short[read];
                System.arraycopy(shortBuf, 0, copy, 0, read);
                recordedChunks.add(copy);
                totalSamples += read;
                int chunkMs = (read * 1000) / SAMPLE_RATE;
                elapsedMs += chunkMs;

                double sumSq = 0;
                int chunkPeakAbs = 0;
                for (int i = 0; i < read; i++) {
                    int av = Math.abs((int) copy[i]);
                    if (av > chunkPeakAbs) chunkPeakAbs = av;
                    sumSq += (double) copy[i] * copy[i];
                }
                double rms = Math.sqrt(sumSq / read);

                // Feed normalized mic RMS into the aurora ring for organic voice-reactive glow
                if (elapsedMs > 700) {
                    final float voiceLevel = (float) Math.min(1.0, Math.max(0.0, (rms - 18.0) / 140.0));
                    mainHandler.post(() -> watchRing.updateVoiceLevel(voiceLevel));
                }

                // Watch 5 hardware mic AGC settles during first 700ms (causes a ramp even in silence).
                // Hysteresis (dual-threshold) VAD solves both problems at once:
                //   - High START threshold (rms >= 55 && chunkPeakAbs >= 140) -> pure silence NEVER false-triggers
                //   - Low KEEP-ALIVE threshold (rms >= 20) once started -> slow/quiet 11-digit numbers NEVER cut off!
                if (elapsedMs > 700) {
                    if (chunkPeakAbs > peakAbs) peakAbs = chunkPeakAbs;
                    if (rms > peakRms) peakRms = rms;
                    if (rms > 0 && rms < minRms) minRms = rms;

                    double baseFloor = (minRms < Double.MAX_VALUE) ? Math.min(minRms, 16.0) : 8.0;
                    double startThresh = Math.max(baseFloor * 3.5, 55.0);
                    double keepAliveThresh = Math.max(baseFloor * 1.8, 20.0);

                    if (!speechStarted) {
                        if (rms >= startThresh && chunkPeakAbs >= 140) {
                            speechMs += chunkMs;
                            if (speechMs >= 100) {
                                speechStarted = true;
                                mainHandler.post(() -> animateStatus("正在收音...", 0xFF7DD3FC));
                            }
                            silentMs = 0;
                        }
                    } else {
                        if (rms >= keepAliveThresh) {
                            speechMs += chunkMs;
                            silentMs = 0;
                        } else {
                            silentMs += chunkMs;
                        }
                    }
                }

                if (elapsedMs % 300 < 100) {
                    final String secStr = String.format(Locale.US, "已录音 %.1f / 4.5 秒", elapsedMs / 1000.0f);
                    mainHandler.post(() -> tvTranscript.setText(secStr));
                }

                // 1.8s trailing silence + 4.5s hard cap so background noise never drags recording to 14s
                if (speechStarted && silentMs >= 1800) {
                    break;
                }
                if (elapsedMs >= 4500) {
                    break;
                }
            }
        } catch (Throwable e) {
            Log.e(TAG, "record error", e);
        } finally {
            isRecording.set(false);
            releaseAudioRecord();
        }

        Log.i(TAG, "Recorded " + elapsedMs + "ms, speechStarted=" + speechStarted
                + ", speechMs=" + speechMs + ", peakRms=" + Math.round(peakRms)
                + ", minRms=" + Math.round(minRms) + ", peakAbs=" + peakAbs);

        // Post-700ms hysteresis gate: pure silence never triggers speechStarted
        if (isDestroyed.get() || totalSamples < SAMPLE_RATE / 4 || !speechStarted
                || speechMs < 100 || peakRms < 55.0 || peakAbs < 140) {
            mainHandler.post(() -> onRecognitionComplete(""));
            return;
        }

        mainHandler.post(() -> {
            watchRing.setMode(WatchRingView.Mode.DECODING);
            updateRouteBadge("识别中", false);
            animateStatus("正在识别...", 0xFFFFFFFF);
            btnAction.setText("请稍候");
            btnAction.setEnabled(false);
            btnAction.setAlpha(0.82f);
        });

        // Wait for background model load if cold-start is still finishing
        if (sCachedRecognizer == null) {
            CountDownLatch latch = sInitLatch;
            if (latch != null) {
                try {
                    latch.await(25, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
            }
        }

        // Normalize real speech cleanly (max 25x)
        float gain = 1.0f;
        if (peakAbs >= 70 && peakAbs < 12000) {
            gain = Math.min(25.0f, 14000.0f / peakAbs);
        }
        int pad = SAMPLE_RATE / 5;
        final float[] samples = new float[pad + totalSamples + pad];
        int offset = pad;
        for (short[] chunk : recordedChunks) {
            for (short s : chunk) {
                float v = (s / 32768.0f) * gain;
                if (v > 1.0f) v = 1.0f;
                else if (v < -1.0f) v = -1.0f;
                samples[offset++] = v;
            }
        }

        // Dispatch decode onto the SAME dedicated MnnEngineThread that created the MNN Module!
        sMnnExecutor.execute(() -> {
            if (isDestroyed.get()) {
                return;
            }
            SherpaMnnLib lib = sMnnLib;
            Pointer rec = sCachedRecognizer;
            if (lib == null || rec == null) {
                final String err = sInitError != null ? sInitError : "模型未就绪";
                mainHandler.post(() -> {
                    btnAction.setEnabled(true);
                    tvStatus.setText("模型加载失败");
                    tvTranscript.setText(err);
                    btnAction.setText("重说");
                });
                return;
            }
            long t0 = System.currentTimeMillis();
            Pointer stream = null;
            Pointer jsonPtr = null;
            try {
                stream = lib.SherpaMnnCreateOfflineStream(rec);
                if (stream == null || Pointer.nativeValue(stream) == 0L) {
                    throw new RuntimeException("SherpaMnnCreateOfflineStream returned null");
                }
                lib.SherpaMnnAcceptWaveformOffline(stream, SAMPLE_RATE, samples, samples.length);
                lib.SherpaMnnDecodeOfflineStream(rec, stream);
                jsonPtr = lib.SherpaMnnGetOfflineStreamResultAsJson(stream);
                String json = (jsonPtr != null) ? jsonPtr.getString(0, "UTF-8") : "{}";
                String text = new JSONObject(json).optString("text", "");
                long decodeMs = System.currentTimeMillis() - t0;
                Log.i(TAG, "VoxNexus-28M-Offline decoded in " + decodeMs + "ms");
                mainHandler.post(() -> {
                    btnAction.setEnabled(true);
                    btnAction.setAlpha(1.0f);
                    onRecognitionComplete(text);
                });
            } catch (Throwable e) {
                Log.e(TAG, "VoxNexus-28M-Offline decode error", e);
                mainHandler.post(() -> {
                    btnAction.setEnabled(true);
                    btnAction.setAlpha(1.0f);
                    onRecognitionComplete("");
                });
            } finally {
                if (jsonPtr != null) {
                    lib.SherpaMnnDestroyOfflineStreamResultJson(jsonPtr);
                }
                if (stream != null) {
                    lib.SherpaMnnDestroyOfflineStream(stream);
                }
            }
        });
    }

    private HomeClient homeClient;
    private boolean screenActive;
    @Override protected void onStart(){
        super.onStart();
        screenActive=true;
    }
    private void watchMessage(String status,String detail,boolean ok){
        pendingTarget=null;
        watchRing.setMode(ok?WatchRingView.Mode.SUCCESS:WatchRingView.Mode.WARN);
        updateRouteBadge("本机语音",true);
        animateStatus(status,ok?0xFF52EECB:0xFFF1F5F9);
        tvTranscript.setText(detail);
        tvTarget.setVisibility(View.GONE);
        btnCancel.setVisibility(View.GONE);
        btnAction.setText("重说");
        btnAction.setEnabled(true);
    }
    private void watchCommand(VoiceCommand cmd){
        pendingTarget=null;
        if(cmd.action.equals("retry")){
            watchMessage("请再说一次","说清开关和设备名",false);
            return;
        }
        if(cmd.action.equals("app")){
            if(!AppLauncher.open(this,cmd.targets.get(0)))
                watchMessage("未找到应用",cmd.targets.get(0),false);
            else finish();
            return;
        }
        if(cmd.targets.size()>1){
            watchMessage("选择设备","未选择不会执行",false);
            new android.app.AlertDialog.Builder(this).setTitle("选择设备")
                .setItems(cmd.targets.toArray(new String[0]),(d,i)->homeRequest(cmd,cmd.targets.get(i)))
                .setNegativeButton("取消",null).show();
        }else if(cmd.targets.get(0).equals("所有灯")){
            watchMessage("请确认","包括招牌灯和厅灯",false);
            new android.app.AlertDialog.Builder(this).setTitle(cmd.action.equals("on")?"打开全部灯？":"关闭全部灯？")
                .setPositiveButton("确认",(d,i)->homeRequest(cmd,"所有灯")).setNegativeButton("取消",null).show();
        }else homeRequest(cmd,cmd.targets.get(0));
    }
    private void homeRequest(VoiceCommand cmd,String target){
        if(!screenActive||isDestroyed.get()||homeClient!=null)return;
        watchMessage("正在连接米家",target,true);
        btnAction.setEnabled(false);
        btnAction.setText("请稍候");
        HomeClient client=new HomeClient();
        homeClient=client;
        bgExecutor.execute(()->{
            String result;
            boolean ok;
            try{
                result=client.control(getFilesDir(),target,cmd.action,cmd.temp);
                ok=result.startsWith("已")||result.startsWith("开启：")||result.startsWith("未查到");
            }catch(Exception e){result="未确认，请查询状态";ok=false;}
            final String msg=result;
            final boolean success=ok;
            mainHandler.post(()->{
                if(isDestroyed.get()||!screenActive||homeClient!=client)return;
                homeClient=null;
                watchMessage("米家 · "+target,msg,success);
                if(msg.length()>18)
                    new android.app.AlertDialog.Builder(this).setMessage(msg).setPositiveButton("知道了",null).show();
            });
        });
    }


    private void onRecognitionComplete(String text) {
        if (isDestroyed.get()) {
            return;
        }
        if (TextUtils.isEmpty(text)) {
            watchRing.setMode(WatchRingView.Mode.WARN);
            updateRouteBadge("待重试", true);
            animateStatus("未听到号码", 0xFFF1F5F9);
            tvTranscript.setText("点击下方重说");
            btnAction.setText("重说");
            btnCancel.setVisibility(View.GONE);
            return;
        }

        tvTranscript.setText(text);

        // 0. Check navigation voice commands first ("骑行导航去..." / "步行导航去..." / "开车导航去..." / "导航去...")
        DialCommandParser.NavIntent nav = DialCommandParser.parseNavigation(text);
        if (nav != null) {
            handleNavigationCommand(nav);
            return;
        }

        if (!screenActive) return;
        VoiceCommand cmd = VoiceCommand.parse(text);
        if(cmd!=null){
            if(cmd.action.equals("retry") && AppLauncher.openExactLabel(this,text)){
                finish();
                return;
            }
            watchCommand(cmd);
            return;
        }

        DialCommandParser.ParseResult parsed = DialCommandParser.parse(text, sCachedContacts);
        if (parsed == null) {
            watchRing.setMode(WatchRingView.Mode.WARN);
            updateRouteBadge("未匹配", true);
            animateStatus("未匹配号码", 0xFFF1F5F9);
            btnAction.setText("重说");
            btnCancel.setVisibility(View.GONE);
            return;
        }

        if (parsed.options!=null) {
            pendingTarget=null;
            btnAction.setText("重说");
            btnCancel.setVisibility(View.GONE);
            animateStatus("请选择联系人",0xFF38BDF8);
            String[] numbers=parsed.options.keySet().toArray(new String[0]);
            String[] labels=new String[numbers.length];
            for(int i=0;i<numbers.length;i++) {
                String n=numbers[i];
                labels[i]=parsed.options.get(n)+" 尾号"+n.substring(Math.max(0,n.length()-4));
            }
            new android.app.AlertDialog.Builder(this).setTitle("点选拨打")
                .setItems(labels,(dlg,k)->executeCallNow(numbers[k]))
                .setNegativeButton("取消",null).show();
            return;
        }

        if (parsed.blockedEmergency) {
            watchRing.setMode(WatchRingView.Mode.ERROR);
            updateRouteBadge("已拦截", false);
            animateStatus("已拦截紧急号码", 0xFFF87171);
            tvTarget.setText(parsed.phoneNumber);
            tvTarget.setVisibility(View.VISIBLE);
            btnAction.setText("重说");
            btnCancel.setVisibility(View.GONE);
            return;
        }

        pendingTarget = parsed;
        String displayLabel = TextUtils.isEmpty(parsed.displayName)
                ? DialCommandParser.formatPhone(parsed.phoneNumber)
                : parsed.displayName + "\n" + DialCommandParser.formatPhone(parsed.phoneNumber);
        tvTarget.setText(displayLabel);
        tvTarget.setAlpha(0f);
        tvTarget.setVisibility(View.VISIBLE);
        tvTarget.animate().alpha(1f).setDuration(220).start();
        vibrateShort();

        // Auto-dial immediately for 11-digit mobile numbers and frequent contacts (11/22/33/66/77/88/99);
        // other contacts and hotlines require manual tap on "拨打"
        if (parsed.autoDial) {
            watchRing.setMode(WatchRingView.Mode.SUCCESS);
            executeCallNow(parsed.phoneNumber);
            return;
        }

        watchRing.setMode(WatchRingView.Mode.SUCCESS);
        updateRouteBadge("确认拨打", false);
        animateStatus("匹配成功", 0xFF38BDF8);
        btnAction.setText("拨打");
        btnCancel.setText("重说");
        btnCancel.setVisibility(View.VISIBLE);
    }

    private void handleNavigationCommand(DialCommandParser.NavIntent nav) {
        watchRing.setMode(WatchRingView.Mode.DECODING);
        tvRouteBadge.setText("● 百度" + nav.modeLabel + " · 搜索中");
        tvRouteBadge.setTextColor(0xFFE0F2FE);
        animateStatus("搜索目的地...", 0xFFFFFFFF);
        tvTranscript.setVisibility(View.VISIBLE);
        tvTranscript.setText(nav.destination);
        tvTarget.setVisibility(View.GONE);
        navListScroll.setVisibility(View.GONE);
        navListContainer.removeAllViews();
        btnAction.setText("请稍候");
        btnAction.setEnabled(false);
        btnAction.setAlpha(0.82f);
        btnCancel.setVisibility(View.GONE);

        bgExecutor.execute(() -> {
            BaiduNavHelper.SearchOutcome outcome = BaiduNavHelper.searchDestination(getApplicationContext(), nav.destination);
            mainHandler.post(() -> {
                if (isDestroyed.get()) return;
                btnAction.setEnabled(true);
                btnAction.setAlpha(1.0f);
                if (outcome.candidates == null || outcome.candidates.isEmpty()) {
                    watchRing.setMode(WatchRingView.Mode.WARN);
                    tvRouteBadge.setText("● 百度" + nav.modeLabel + " · 未找到");
                    tvRouteBadge.setTextColor(0xFF7DD3FC);
                    animateStatus(outcome.errorMessage != null ? outcome.errorMessage : "未找到地点", 0xFFF1F5F9);
                    btnAction.setText("重说");
                    return;
                }
                showNavCandidates(nav, outcome.candidates);
            });
        });
    }

    private void showNavCandidates(DialCommandParser.NavIntent nav, List<BaiduNavHelper.PoiCandidate> candidates) {
        watchRing.setMode(WatchRingView.Mode.SUCCESS);
        tvRouteBadge.setText("● " + nav.modeLabel + "导航 · 点选目的地");
        tvRouteBadge.setTextColor(0xFFE0F2FE);
        tvStatus.setVisibility(View.GONE);
        tvTranscript.setVisibility(View.GONE);
        tvTarget.setVisibility(View.GONE);

        navListContainer.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int padH = Math.round(10 * d);
        int padV = Math.round(6 * d);
        int gap = Math.round(5 * d);

        for (BaiduNavHelper.PoiCandidate poi : candidates) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_poi_item);
            card.setPadding(padH, padV, padH, padV);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = gap;
            card.setLayoutParams(lp);

            TextView tvName = new TextView(this);
            tvName.setText(poi.name);
            tvName.setTextColor(0xFFFFFFFF);
            tvName.setTextSize(13f);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(tvName);

            String dist = poi.formatDistance();
            String meta = !TextUtils.isEmpty(dist) && !TextUtils.isEmpty(poi.address)
                    ? dist + " · " + poi.address
                    : (!TextUtils.isEmpty(dist) ? dist : poi.address);
            if (!TextUtils.isEmpty(meta)) {
                TextView tvMeta = new TextView(this);
                tvMeta.setText(meta);
                tvMeta.setTextColor(0xFF94A3B8);
                tvMeta.setTextSize(10.5f);
                tvMeta.setMaxLines(1);
                tvMeta.setEllipsize(TextUtils.TruncateAt.END);
                card.addView(tvMeta);
            }

            card.setOnClickListener(v -> {
                vibrateShort();
                boolean ok = BaiduNavHelper.launchBaiduWatchNav(MainActivity.this, poi, nav.mode);
                if (ok) {
                    finish();
                } else {
                    tvStatus.setVisibility(View.VISIBLE);
                    animateStatus("未安装百度地图", 0xFFF87171);
                }
            });
            navListContainer.addView(card);
        }

        navListScroll.setAlpha(0f);
        navListScroll.setVisibility(View.VISIBLE);
        navListScroll.animate().alpha(1f).setDuration(220).start();
        vibrateShort();

        btnAction.setText("重说");
        btnCancel.setVisibility(View.GONE);
    }

    private void animateStatus(String text, int color) {
        if (tvStatus == null) return;
        tvStatus.setVisibility(View.VISIBLE);
        if (text.equals(String.valueOf(tvStatus.getText()))) {
            tvStatus.setTextColor(color);
            return;
        }
        tvStatus.animate().cancel();
        tvStatus.setAlpha(0.35f);
        tvStatus.setText(text);
        tvStatus.setTextColor(color);
        tvStatus.animate().alpha(1f).setDuration(220).start();
    }

    private void updateRouteBadge(String stateLabel, boolean blueTint) {
        if (tvRouteBadge == null) return;
        PhoneAccountHandle chosen = pickAutoPhoneAccount();
        boolean isBt = chosen != null && chosen.getComponentName() != null
                && "com.android.bluetooth".equals(chosen.getComponentName().getPackageName());
        String route = isBt ? "蓝牙" : "eSIM";
        tvRouteBadge.setText("● " + route + " · " + stateLabel);
        tvRouteBadge.setTextColor(blueTint ? 0xFF7DD3FC : 0xFFE0F2FE);
    }

    private PhoneAccountHandle pickAutoPhoneAccount() {
        try {
            TelecomManager tm = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
            if (tm == null) {
                return null;
            }
            List<PhoneAccountHandle> accounts = tm.getCallCapablePhoneAccounts();
            PhoneAccountHandle btHandle = null;
            PhoneAccountHandle esimHandle = null;
            if (accounts != null) {
                for (PhoneAccountHandle handle : accounts) {
                    if (handle == null || handle.getComponentName() == null) continue;
                    String pkg = handle.getComponentName().getPackageName();
                    if ("com.android.bluetooth".equals(pkg)) {
                        btHandle = handle;
                    } else if ("com.android.phone".equals(pkg)) {
                        esimHandle = handle;
                    }
                }
            }
            // Auto route: Bluetooth HFP when connected, otherwise watch eSIM
            return btHandle != null ? btHandle : esimHandle;
        } catch (SecurityException e) {
            Log.w(TAG, "Cannot query PhoneAccounts", e);
        }
        return null;
    }

    private void executeCallNow(String phoneNumber) {
        pendingTarget = null;
        Uri uri = Uri.parse("tel:" + Uri.encode(phoneNumber));
        PhoneAccountHandle chosen = pickAutoPhoneAccount();
        boolean isBt = chosen != null && chosen.getComponentName() != null
                && "com.android.bluetooth".equals(chosen.getComponentName().getPackageName());
        tvStatus.setText(isBt ? "正在蓝牙呼叫..." : "正在 eSIM 呼叫...");

        try {
            TelecomManager tm = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
            if (tm != null && chosen != null) {
                Bundle extras = new Bundle();
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, chosen);
                Log.i(TAG, "Auto-routing call via " + (isBt ? "Bluetooth" : "eSIM") + " handle=" + chosen);
                tm.placeCall(uri, extras);
                finish();
                return;
            }
        } catch (Exception e) {
            Log.w(TAG, "placeCall fallback to ACTION_CALL", e);
        }

        try {
            Intent intent = new Intent(Intent.ACTION_CALL, uri);
            if (chosen != null) {
                intent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, chosen);
            }
            startActivity(intent);
            finish();
        } catch (Exception e) {
            tvStatus.setText("拨号失败");
            tvTranscript.setText(String.valueOf(e.getMessage()));
            btnAction.setText("重说");
            btnCancel.setVisibility(View.GONE);
        }
    }

    private void stopRecordThread() {
        isRecording.set(false);
        releaseAudioRecord();
        if (recordThread != null) {
            try {
                recordThread.join(400);
            } catch (InterruptedException ignored) {
            }
            recordThread = null;
        }
    }

    private synchronized void releaseAudioRecord() {
        if (audioRecord != null) {
            try {
                if (audioRecord.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop();
                }
            } catch (Exception ignored) {
            }
            try {
                audioRecord.release();
            } catch (Exception ignored) {
            }
            audioRecord = null;
        }
    }

    private void vibrateShort() {
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                v.vibrate(VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onStop() {
        screenActive=false;
        if(homeClient!=null){
            homeClient.cancel();
            homeClient=null;
            btnAction.setEnabled(true);
            btnAction.setText("重说");
            tvTranscript.setText("请查询设备状态");
        }
        super.onStop();
        stopRecordThread();
    }

    @Override
    protected void onDestroy() {
        isDestroyed.set(true);
        stopRecordThread();
        bgExecutor.shutdownNow();
        super.onDestroy();
    }
}
