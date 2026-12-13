package com.watch5.voicedialer;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;

/**
 * Direct JNA binding to VoxNexus-sherpa-mnn (MNN 3.6.2) C API for sub-second cold start.
 */
public interface SherpaMnnLib extends Library {

    static SherpaMnnLib load() {
        System.loadLibrary("MNN");
        return Native.load("sherpa-mnn-c-api", SherpaMnnLib.class);
    }

    @Structure.FieldOrder({"sample_rate", "feature_dim"})
    class FeatureConfig extends Structure implements Structure.ByValue {
        public int sample_rate;
        public int feature_dim;
    }

    @Structure.FieldOrder({"encoder", "decoder", "joiner"})
    class OfflineTransducerModelConfig extends Structure implements Structure.ByValue {
        public String encoder;
        public String decoder;
        public String joiner;
    }

    @Structure.FieldOrder({"model"})
    class OfflineParaformerModelConfig extends Structure implements Structure.ByValue {
        public String model;
    }

    @Structure.FieldOrder({"model"})
    class OfflineNemoEncDecCtcModelConfig extends Structure implements Structure.ByValue {
        public String model;
    }

    @Structure.FieldOrder({"encoder", "decoder", "language", "task", "tail_paddings"})
    class OfflineWhisperModelConfig extends Structure implements Structure.ByValue {
        public String encoder;
        public String decoder;
        public String language;
        public String task;
        public int tail_paddings;
    }

    @Structure.FieldOrder({"model"})
    class OfflineTdnnModelConfig extends Structure implements Structure.ByValue {
        public String model;
    }

    @Structure.FieldOrder({"model", "language", "use_itn"})
    class OfflineSenseVoiceModelConfig extends Structure implements Structure.ByValue {
        public String model;
        public String language;
        public int use_itn;
    }

    @Structure.FieldOrder({"preprocessor", "encoder", "uncached_decoder", "cached_decoder"})
    class OfflineMoonshineModelConfig extends Structure implements Structure.ByValue {
        public String preprocessor;
        public String encoder;
        public String uncached_decoder;
        public String cached_decoder;
    }

    @Structure.FieldOrder({"encoder", "decoder"})
    class OfflineFireRedAsrModelConfig extends Structure implements Structure.ByValue {
        public String encoder;
        public String decoder;
    }

    @Structure.FieldOrder({
            "transducer", "paraformer", "nemo_ctc", "whisper", "tdnn",
            "tokens", "num_threads", "debug", "provider", "model_type",
            "modeling_unit", "bpe_vocab", "telespeech_ctc",
            "sense_voice", "moonshine", "fire_red_asr"
    })
    class OfflineModelConfig extends Structure implements Structure.ByValue {
        public OfflineTransducerModelConfig transducer = new OfflineTransducerModelConfig();
        public OfflineParaformerModelConfig paraformer = new OfflineParaformerModelConfig();
        public OfflineNemoEncDecCtcModelConfig nemo_ctc = new OfflineNemoEncDecCtcModelConfig();
        public OfflineWhisperModelConfig whisper = new OfflineWhisperModelConfig();
        public OfflineTdnnModelConfig tdnn = new OfflineTdnnModelConfig();

        public String tokens;
        public int num_threads;
        public int debug;
        public String provider;
        public String model_type;
        public String modeling_unit;
        public String bpe_vocab;
        public String telespeech_ctc;

        public OfflineSenseVoiceModelConfig sense_voice = new OfflineSenseVoiceModelConfig();
        public OfflineMoonshineModelConfig moonshine = new OfflineMoonshineModelConfig();
        public OfflineFireRedAsrModelConfig fire_red_asr = new OfflineFireRedAsrModelConfig();
    }

    @Structure.FieldOrder({"model", "scale"})
    class OfflineLMConfig extends Structure implements Structure.ByValue {
        public String model;
        public float scale;
    }

    @Structure.FieldOrder({
            "feat_config", "model_config", "lm_config",
            "decoding_method", "max_active_paths",
            "hotwords_file", "hotwords_score",
            "rule_fsts", "rule_fars", "blank_penalty"
    })
    class OfflineRecognizerConfig extends Structure {
        public FeatureConfig feat_config = new FeatureConfig();
        public OfflineModelConfig model_config = new OfflineModelConfig();
        public OfflineLMConfig lm_config = new OfflineLMConfig();

        public String decoding_method;
        public int max_active_paths;
        public String hotwords_file;
        public float hotwords_score;
        public String rule_fsts;
        public String rule_fars;
        public float blank_penalty;
    }

    Pointer SherpaMnnCreateOfflineRecognizer(OfflineRecognizerConfig config);

    void SherpaMnnDestroyOfflineRecognizer(Pointer recognizer);

    Pointer SherpaMnnCreateOfflineStream(Pointer recognizer);

    void SherpaMnnDestroyOfflineStream(Pointer stream);

    void SherpaMnnAcceptWaveformOffline(Pointer stream, int sample_rate, float[] samples, int n);

    void SherpaMnnDecodeOfflineStream(Pointer recognizer, Pointer stream);

    Pointer SherpaMnnGetOfflineStreamResultAsJson(Pointer stream);

    void SherpaMnnDestroyOfflineStreamResultJson(Pointer s);
}
