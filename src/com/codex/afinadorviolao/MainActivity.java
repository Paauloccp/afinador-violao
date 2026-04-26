package com.codex.afinadorviolao;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQUEST_RECORD_AUDIO = 7;
    private static final int SOURCE_SAMPLE_RATE = 44100;
    private static final int DOWNSAMPLE_FACTOR = 2;
    private static final int ANALYSIS_SAMPLE_RATE = SOURCE_SAMPLE_RATE / DOWNSAMPLE_FACTOR;
    private static final int READ_CHUNK = 512;
    private static final int ANALYSIS_WINDOW = 4096;
    private static final int UI_UPDATE_INTERVAL_MS = 32;
    private static final double MIN_FREQUENCY = 55.0;
    private static final double MAX_FREQUENCY = 500.0;
    private static final int MAX_HARMONIC = 6;

    private static final int BACKGROUND = Color.rgb(16, 18, 23);
    private static final int SURFACE = Color.rgb(27, 31, 38);
    private static final int TEXT = Color.rgb(246, 241, 232);
    private static final int MUTED = Color.rgb(164, 169, 178);
    private static final int GREEN = Color.rgb(76, 195, 138);
    private static final int YELLOW = Color.rgb(224, 184, 77);
    private static final int RED = Color.rgb(240, 108, 100);

    private static final String[] STRING_NOTES = {"E2", "A2", "D3", "G3", "B3", "E4"};
    private static final String[] STRING_LABELS = {
            "6a Mi", "5a La", "4a Re", "3a Sol", "2a Si", "1a Mi"
    };
    private static final double[] STRING_FREQUENCIES = {
            82.4069, 110.0000, 146.8324, 195.9977, 246.9417, 329.6276
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final TextView[] stringViews = new TextView[STRING_NOTES.length];

    private TextView noteView;
    private TextView centsView;
    private TextView statusView;
    private TextView frequencyView;
    private NeedleView needleView;
    private Button actionButton;

    private volatile boolean listening;
    private volatile int fixedTargetIndex = -1;
    private volatile int stableTargetIndex = -1;
    private Thread audioThread;
    private AudioRecord audioRecord;
    private float displayCents;
    private boolean hasDisplayCents;
    private int lastDisplayTargetIndex = -1;
    private int missedReadings;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);

        setContentView(createContentView());
        updateIdleState();
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopListening();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_RECORD_AUDIO) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                startListening();
            } else {
                statusView.setText("Microfone negado");
                actionButton.setText("Permitir microfone");
            }
        }
    }

    private View createContentView() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(BACKGROUND);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(20), dp(22), dp(20), dp(22));
        scrollView.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        TextView title = text("Afinador Violão", 28, TEXT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, matchWrap());

        statusView = text("", 16, MUTED, Typeface.NORMAL);
        statusView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = matchWrap();
        statusParams.setMargins(0, dp(8), 0, dp(10));
        root.addView(statusView, statusParams);

        noteView = text("--", 72, TEXT, Typeface.BOLD);
        noteView.setGravity(Gravity.CENTER);
        noteView.setIncludeFontPadding(false);
        root.addView(noteView, matchWrap());

        centsView = text("0 cents", 26, GREEN, Typeface.BOLD);
        centsView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams centsParams = matchWrap();
        centsParams.setMargins(0, dp(2), 0, dp(12));
        root.addView(centsView, centsParams);

        needleView = new NeedleView(this);
        LinearLayout.LayoutParams needleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(170)
        );
        needleParams.setMargins(0, dp(4), 0, dp(12));
        root.addView(needleView, needleParams);

        frequencyView = text("", 16, MUTED, Typeface.NORMAL);
        frequencyView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams freqParams = matchWrap();
        freqParams.setMargins(0, 0, 0, dp(18));
        root.addView(frequencyView, freqParams);

        LinearLayout stringRow = new LinearLayout(this);
        stringRow.setOrientation(LinearLayout.HORIZONTAL);
        stringRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        rowParams.setMargins(0, 0, 0, dp(18));
        root.addView(stringRow, rowParams);

        for (int i = 0; i < STRING_NOTES.length; i++) {
            final int stringIndex = i;
            TextView stringView = text(STRING_NOTES[i] + "\n" + STRING_LABELS[i], 13, MUTED, Typeface.BOLD);
            stringView.setGravity(Gravity.CENTER);
            stringView.setMinHeight(dp(58));
            stringView.setBackground(rounded(SURFACE, dp(8), Color.rgb(48, 54, 64), 1));
            stringView.setOnClickListener(v -> {
                if (fixedTargetIndex == stringIndex) {
                    fixedTargetIndex = -1;
                    stableTargetIndex = -1;
                } else {
                    fixedTargetIndex = stringIndex;
                    stableTargetIndex = stringIndex;
                }
                hasDisplayCents = false;
                missedReadings = 0;
                if (listening) {
                    statusView.setText(fixedTargetIndex >= 0 ? "Alvo " + STRING_NOTES[fixedTargetIndex] : "Auto");
                    highlightString(fixedTargetIndex, 10.0);
                } else {
                    updateIdleState();
                }
            });
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
            );
            itemParams.setMargins(dp(3), 0, dp(3), 0);
            stringRow.addView(stringView, itemParams);
            stringViews[i] = stringView;
        }

        actionButton = new Button(this);
        actionButton.setAllCaps(false);
        actionButton.setTextColor(Color.rgb(8, 11, 12));
        actionButton.setTextSize(17);
        actionButton.setTypeface(Typeface.DEFAULT_BOLD);
        actionButton.setBackground(rounded(GREEN, dp(10), GREEN, 0));
        actionButton.setMinHeight(dp(52));
        actionButton.setOnClickListener(v -> {
            if (!hasRecordPermission()) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO);
            } else if (listening) {
                stopListening();
            } else {
                startListening();
            }
        });
        root.addView(actionButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(54)
        ));

        return scrollView;
    }

    private void startListening() {
        if (listening) {
            return;
        }
        if (!hasRecordPermission()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_RECORD_AUDIO);
            return;
        }

        int minBytes = AudioRecord.getMinBufferSize(
                SOURCE_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
        );
        int bufferShorts = Math.max(READ_CHUNK * 8, Math.max(1, minBytes / 2));
        audioRecord = createAudioRecord(bufferShorts);

        if (audioRecord == null || audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            statusView.setText("Nao foi possivel abrir o microfone");
            releaseRecorder();
            return;
        }

        listening = true;
        actionButton.setText("Pausar afinador");
        statusView.setText("Ouvindo");
        audioRecord.startRecording();

        audioThread = new Thread(this::runAudioLoop, "TunerAudio");
        audioThread.start();
    }

    private AudioRecord createAudioRecord(int bufferShorts) {
        int[] sources;
        if (Build.VERSION.SDK_INT >= 24) {
            sources = new int[]{
                    MediaRecorder.AudioSource.UNPROCESSED,
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.MIC
            };
        } else {
            sources = new int[]{
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    MediaRecorder.AudioSource.MIC
            };
        }

        for (int source : sources) {
            try {
                AudioRecord recorder = new AudioRecord(
                        source,
                        SOURCE_SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferShorts * 2
                );
                if (recorder.getState() == AudioRecord.STATE_INITIALIZED) {
                    return recorder;
                }
                recorder.release();
            } catch (IllegalArgumentException ignored) {
                // Some devices advertise sources they cannot actually open.
            }
        }
        return null;
    }

    private void runAudioLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);

        short[] audio = new short[READ_CHUNK];
        float[] ring = new float[ANALYSIS_WINDOW];
        float[] analysis = new float[ANALYSIS_WINDOW];
        int ringIndex = 0;
        int samplesInWindow = 0;
        long lastUiUpdate = 0L;
        boolean hasCarry = false;
        short carry = 0;

        while (listening) {
            AudioRecord recorder = audioRecord;
            if (recorder == null) {
                break;
            }

            int read = recorder.read(audio, 0, audio.length);
            if (read <= 0) {
                continue;
            }

            int audioIndex = 0;
            if (hasCarry && read > 0) {
                ring[ringIndex] = (carry + audio[0]) / 65536f;
                ringIndex = (ringIndex + 1) % ANALYSIS_WINDOW;
                if (samplesInWindow < ANALYSIS_WINDOW) {
                    samplesInWindow++;
                }
                hasCarry = false;
                audioIndex = 1;
            }

            while (audioIndex + 1 < read) {
                ring[ringIndex] = (audio[audioIndex] + audio[audioIndex + 1]) / 65536f;
                ringIndex = (ringIndex + 1) % ANALYSIS_WINDOW;
                if (samplesInWindow < ANALYSIS_WINDOW) {
                    samplesInWindow++;
                }
                audioIndex += DOWNSAMPLE_FACTOR;
            }

            if (audioIndex < read) {
                carry = audio[audioIndex];
                hasCarry = true;
            }

            if (samplesInWindow < ANALYSIS_WINDOW) {
                continue;
            }

            long now = System.currentTimeMillis();
            if (now - lastUiUpdate >= UI_UPDATE_INTERVAL_MS) {
                lastUiUpdate = now;
                copyRingToAnalysis(ring, ringIndex, analysis);
                PitchResult pitch = detectPitch(analysis, ANALYSIS_WINDOW);
                TunerReading reading = mapToGuitarReading(pitch);
                mainHandler.post(() -> updateTuner(reading));
            }
        }

        releaseRecorder();
    }

    private static void copyRingToAnalysis(float[] ring, int ringIndex, float[] analysis) {
        int firstLength = ring.length - ringIndex;
        System.arraycopy(ring, ringIndex, analysis, 0, firstLength);
        if (ringIndex > 0) {
            System.arraycopy(ring, 0, analysis, firstLength, ringIndex);
        }
    }

    private void stopListening() {
        if (!listening && audioRecord == null) {
            updateIdleState();
            return;
        }

        listening = false;
        AudioRecord recorder = audioRecord;
        if (recorder != null) {
            try {
                recorder.stop();
            } catch (IllegalStateException ignored) {
                // The recorder may already be stopped while the activity is pausing.
            }
        }
        updateIdleState();
    }

    private void releaseRecorder() {
        AudioRecord recorder = audioRecord;
        audioRecord = null;
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception ignored) {
                // Release best-effort; the next start creates a fresh AudioRecord.
            }
        }
    }

    private void updateIdleState() {
        if (actionButton == null) {
            return;
        }
        if (hasRecordPermission()) {
            statusView.setText(fixedTargetIndex >= 0 ? "Alvo " + STRING_NOTES[fixedTargetIndex] : "Pronto");
            actionButton.setText("Iniciar afinador");
        } else {
            statusView.setText("Permita o microfone");
            actionButton.setText("Permitir microfone");
        }
        noteView.setText("--");
        centsView.setText("0 cents");
        centsView.setTextColor(GREEN);
        frequencyView.setText(fixedTargetIndex >= 0
                ? String.format(Locale.US, "Alvo %.1f Hz", STRING_FREQUENCIES[fixedTargetIndex])
                : "E A D G B E");
        needleView.setReading(0f, false);
        highlightString(fixedTargetIndex, 10.0);
        hasDisplayCents = false;
        lastDisplayTargetIndex = -1;
        missedReadings = 0;
    }

    private void updateTuner(TunerReading reading) {
        if (!listening) {
            return;
        }

        if (!reading.valid) {
            missedReadings++;
            if (missedReadings < 7) {
                return;
            }
            statusView.setText("Ouvindo");
            noteView.setText(fixedTargetIndex >= 0 ? STRING_NOTES[fixedTargetIndex] : "--");
            centsView.setText("sinal fraco");
            centsView.setTextColor(MUTED);
            frequencyView.setText(fixedTargetIndex >= 0
                    ? String.format(Locale.US, "Alvo %.1f Hz", STRING_FREQUENCIES[fixedTargetIndex])
                    : "E A D G B E");
            needleView.setReading(0f, false);
            highlightString(fixedTargetIndex, 10.0);
            hasDisplayCents = false;
            return;
        }

        missedReadings = 0;
        int targetIndex = reading.stringIndex;
        double targetFrequency = reading.targetFrequency;
        double cents = reading.cents;
        float clampedCents = (float) Math.max(-50.0, Math.min(50.0, cents));
        if (!hasDisplayCents || lastDisplayTargetIndex != targetIndex) {
            displayCents = clampedCents;
            hasDisplayCents = true;
        } else {
            displayCents += (clampedCents - displayCents) * 0.55f;
        }
        lastDisplayTargetIndex = targetIndex;

        noteView.setText(STRING_NOTES[targetIndex]);
        centsView.setText(String.format(Locale.US, "%+.0f cents", cents));
        centsView.setTextColor(colorForCents(cents));
        frequencyView.setText(String.format(
                Locale.US,
                "%.1f Hz  alvo %.1f Hz",
                reading.frequency,
                targetFrequency
        ));

        if (Math.abs(cents) <= 4.0) {
            statusView.setText("Afinado");
        } else if (cents < 0.0) {
            statusView.setText("Grave: aperte");
        } else {
            statusView.setText("Agudo: afrouxe");
        }

        needleView.setReading(displayCents, true);
        highlightString(targetIndex, cents);
    }

    private static PitchResult detectPitch(float[] samples, int length) {
        if (length < 2048) {
            return PitchResult.invalid();
        }

        double mean = 0.0;
        for (int i = 0; i < length; i++) {
            mean += samples[i];
        }
        mean /= length;

        double energy = 0.0;
        float maxAbs = 0f;
        for (int i = 0; i < length; i++) {
            float centered = (float) (samples[i] - mean);
            samples[i] = centered;
            energy += centered * centered;
            maxAbs = Math.max(maxAbs, Math.abs(centered));
        }
        double rms = Math.sqrt(energy / length);
        if (rms < 0.0035 || maxAbs < 0.012f) {
            return PitchResult.invalid();
        }

        int minTau = Math.max(2, (int) (ANALYSIS_SAMPLE_RATE / MAX_FREQUENCY));
        int maxTau = Math.min((int) (ANALYSIS_SAMPLE_RATE / MIN_FREQUENCY), length - 2);
        double[] nsdf = new double[maxTau + 1];
        nsdf[0] = 1.0;

        for (int tau = 1; tau <= maxTau; tau++) {
            double acf = 0.0;
            double divisor = 0.0;
            int limit = length - tau;
            for (int i = 0; i < limit; i++) {
                double left = samples[i];
                double right = samples[i + tau];
                acf += left * right;
                divisor += left * left + right * right;
            }
            nsdf[tau] = divisor > 0.0 ? (2.0 * acf / divisor) : 0.0;
        }

        double highestPeak = 0.0;
        int highestTau = -1;
        for (int tau = minTau + 1; tau < maxTau; tau++) {
            if (isPeak(nsdf, tau) && nsdf[tau] > highestPeak) {
                highestPeak = nsdf[tau];
                highestTau = tau;
            }
        }

        if (highestTau < 0 || highestPeak < 0.36) {
            return PitchResult.invalid();
        }

        double threshold = Math.max(0.50, highestPeak * 0.82);
        int tauEstimate = -1;
        for (int tau = minTau + 1; tau < maxTau; tau++) {
            if (isPeak(nsdf, tau) && nsdf[tau] >= threshold) {
                tauEstimate = tau;
                break;
            }
        }
        if (tauEstimate < 0) {
            tauEstimate = highestTau;
        }

        double betterTau = tauEstimate;
        if (tauEstimate > 1 && tauEstimate < maxTau) {
            double left = nsdf[tauEstimate - 1];
            double middle = nsdf[tauEstimate];
            double right = nsdf[tauEstimate + 1];
            double denominator = left - (2.0 * middle) + right;
            if (Math.abs(denominator) > 0.000001) {
                betterTau = tauEstimate + (0.5 * (left - right) / denominator);
            }
        }

        double frequency = ANALYSIS_SAMPLE_RATE / betterTau;
        if (frequency < MIN_FREQUENCY || frequency > MAX_FREQUENCY) {
            return PitchResult.invalid();
        }
        return PitchResult.valid(frequency, nsdf[tauEstimate], rms);
    }

    private static boolean isPeak(double[] values, int index) {
        return values[index] > 0.0
                && values[index] >= values[index - 1]
                && values[index] > values[index + 1];
    }

    private TunerReading mapToGuitarReading(PitchResult pitch) {
        if (!pitch.valid) {
            return TunerReading.invalid();
        }

        HarmonicMatch match;
        int fixed = fixedTargetIndex;
        if (fixed >= 0) {
            match = bestHarmonicForString(pitch.frequency, fixed, true);
        } else {
            match = bestHarmonicForAllStrings(pitch.frequency);
        }

        if (match == null) {
            return TunerReading.invalid();
        }

        stableTargetIndex = match.stringIndex;
        double correctedFrequency = pitch.frequency / match.harmonic;
        double targetFrequency = STRING_FREQUENCIES[match.stringIndex];
        double cents = centsBetween(correctedFrequency, targetFrequency);
        return TunerReading.valid(
                match.stringIndex,
                correctedFrequency,
                targetFrequency,
                cents,
                pitch.clarity,
                match.harmonic
        );
    }

    private HarmonicMatch bestHarmonicForAllStrings(double frequency) {
        HarmonicMatch best = null;
        for (int i = 0; i < STRING_FREQUENCIES.length; i++) {
            HarmonicMatch candidate = bestHarmonicForString(frequency, i, false);
            if (candidate != null && (best == null || candidate.score < best.score)) {
                best = candidate;
            }
        }
        return best;
    }

    private HarmonicMatch bestHarmonicForString(double frequency, int stringIndex, boolean fixed) {
        HarmonicMatch best = null;
        for (int harmonic = 1; harmonic <= MAX_HARMONIC; harmonic++) {
            double harmonicFrequency = STRING_FREQUENCIES[stringIndex] * harmonic;
            if (harmonicFrequency < MIN_FREQUENCY || harmonicFrequency > MAX_FREQUENCY * 1.04) {
                continue;
            }
            double cents = centsBetween(frequency, harmonicFrequency);
            double distance = Math.abs(cents);
            double score = distance + (harmonic - 1) * (fixed ? 4.0 : 18.0);
            if (!fixed && stringIndex == stableTargetIndex) {
                score -= 10.0;
            }
            if (!fixed && harmonic > 1 && distance > 95.0) {
                score += 120.0;
            }
            if (best == null || score < best.score) {
                best = new HarmonicMatch(stringIndex, harmonic, cents, score);
            }
        }
        return best;
    }

    private static int nearestString(double frequency) {
        int best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < STRING_FREQUENCIES.length; i++) {
            double distance = Math.abs(centsBetween(frequency, STRING_FREQUENCIES[i]));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    private static double centsBetween(double frequency, double targetFrequency) {
        return 1200.0 * Math.log(frequency / targetFrequency) / Math.log(2.0);
    }

    private void highlightString(int selected, double cents) {
        for (int i = 0; i < stringViews.length; i++) {
            TextView view = stringViews[i];
            if (i == selected) {
                int color = colorForCents(cents);
                view.setTextColor(Color.rgb(8, 11, 12));
                view.setBackground(rounded(color, dp(8), color, 0));
            } else {
                view.setTextColor(MUTED);
                view.setBackground(rounded(SURFACE, dp(8), Color.rgb(48, 54, 64), 1));
            }
        }
    }

    private static int colorForCents(double cents) {
        double distance = Math.abs(cents);
        if (distance <= 4.0) {
            return GREEN;
        }
        if (distance <= 15.0) {
            return YELLOW;
        }
        return RED;
    }

    private boolean hasRecordPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private TextView text(String value, int sp, int color, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, style);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
    }

    private GradientDrawable rounded(int fill, int radius, int stroke, int strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) {
            drawable.setStroke(dp(strokeWidth), stroke);
        }
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class PitchResult {
        final boolean valid;
        final double frequency;
        final double clarity;
        final double rms;

        private PitchResult(boolean valid, double frequency, double clarity, double rms) {
            this.valid = valid;
            this.frequency = frequency;
            this.clarity = clarity;
            this.rms = rms;
        }

        static PitchResult valid(double frequency, double clarity, double rms) {
            return new PitchResult(true, frequency, clarity, rms);
        }

        static PitchResult invalid() {
            return new PitchResult(false, 0.0, 0.0, 0.0);
        }
    }

    private static final class TunerReading {
        final boolean valid;
        final int stringIndex;
        final double frequency;
        final double targetFrequency;
        final double cents;
        final double clarity;
        final int harmonic;

        private TunerReading(
                boolean valid,
                int stringIndex,
                double frequency,
                double targetFrequency,
                double cents,
                double clarity,
                int harmonic
        ) {
            this.valid = valid;
            this.stringIndex = stringIndex;
            this.frequency = frequency;
            this.targetFrequency = targetFrequency;
            this.cents = cents;
            this.clarity = clarity;
            this.harmonic = harmonic;
        }

        static TunerReading valid(
                int stringIndex,
                double frequency,
                double targetFrequency,
                double cents,
                double clarity,
                int harmonic
        ) {
            return new TunerReading(true, stringIndex, frequency, targetFrequency, cents, clarity, harmonic);
        }

        static TunerReading invalid() {
            return new TunerReading(false, -1, 0.0, 0.0, 0.0, 0.0, 1);
        }
    }

    private static final class HarmonicMatch {
        final int stringIndex;
        final int harmonic;
        final double cents;
        final double score;

        HarmonicMatch(int stringIndex, int harmonic, double cents, double score) {
            this.stringIndex = stringIndex;
            this.harmonic = harmonic;
            this.cents = cents;
            this.score = score;
        }
    }

    public static final class NeedleView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float cents;
        private boolean active;

        public NeedleView(android.content.Context context) {
            super(context);
        }

        public void setReading(float cents, boolean active) {
            this.cents = cents;
            this.active = active;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            int width = getWidth();
            int height = getHeight();
            float centerX = width / 2f;
            float centerY = height * 0.88f;
            float radius = Math.min(width * 0.42f, height * 0.82f);
            RectF arc = new RectF(centerX - radius, centerY - radius, centerX + radius, centerY + radius);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(12f);
            paint.setColor(Color.rgb(48, 54, 64));
            canvas.drawArc(arc, 200f, 140f, false, paint);

            paint.setStrokeWidth(10f);
            paint.setColor(RED);
            canvas.drawArc(arc, 200f, 48f, false, paint);
            paint.setColor(GREEN);
            canvas.drawArc(arc, 248f, 44f, false, paint);
            paint.setColor(RED);
            canvas.drawArc(arc, 292f, 48f, false, paint);

            paint.setStrokeWidth(3f);
            for (int mark = -50; mark <= 50; mark += 10) {
                float angle = (float) Math.toRadians(270f + mark * 1.4f);
                float inner = radius - (mark % 50 == 0 ? 24f : 16f);
                float outer = radius + 2f;
                paint.setColor(mark == 0 ? GREEN : Color.rgb(119, 126, 137));
                canvas.drawLine(
                        centerX + (float) Math.cos(angle) * inner,
                        centerY + (float) Math.sin(angle) * inner,
                        centerX + (float) Math.cos(angle) * outer,
                        centerY + (float) Math.sin(angle) * outer,
                        paint
                );
            }

            float needleAngle = (float) Math.toRadians(270f + cents * 1.4f);
            paint.setColor(active ? needleColor(cents) : Color.rgb(91, 97, 108));
            paint.setStrokeWidth(7f);
            canvas.drawLine(
                    centerX,
                    centerY,
                    centerX + (float) Math.cos(needleAngle) * (radius - 34f),
                    centerY + (float) Math.sin(needleAngle) * (radius - 34f),
                    paint
            );

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(TEXT);
            canvas.drawCircle(centerX, centerY, 11f, paint);
            paint.setColor(active ? needleColor(cents) : Color.rgb(91, 97, 108));
            canvas.drawCircle(centerX, centerY, 6f, paint);
        }

        private static int needleColor(float cents) {
            float distance = Math.abs(cents);
            if (distance <= 4f) {
                return GREEN;
            }
            if (distance <= 15f) {
                return YELLOW;
            }
            return RED;
        }
    }
}
