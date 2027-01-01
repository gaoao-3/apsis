use rusty_opus::{Application, Bandwidth, OpusDecoder, OpusEncoder, SignalType};
use std::collections::HashMap;
use std::f32::consts::PI;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Mutex;

pub const HUB_UPLINK_SAMPLE_RATE: u32 = 16_000;
pub const HUB_DOWNLINK_SAMPLE_RATE: u32 = 24_000;
pub const DEFAULT_OPUS_BITRATE_BPS: u32 = 24_000;
pub const OPUS_FRAME_MS: u32 = 20;
const DEFAULT_VAD_THRESHOLD_DB: f64 = -42.0;
const VAD_HANGOVER_MS: f32 = 240.0;
const MAX_OPUS_PACKET_BYTES: usize = 1500;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum VoiceCodec {
    Pcm,
    Opus,
}

impl VoiceCodec {
    pub fn parse(raw: Option<&str>) -> Self {
        match raw.map(str::trim).map(str::to_ascii_lowercase).as_deref() {
            Some("opus") => Self::Opus,
            _ => Self::Pcm,
        }
    }

    pub fn as_str(self) -> &'static str {
        match self {
            Self::Pcm => "pcm",
            Self::Opus => "opus",
        }
    }
}

#[derive(Debug, Clone)]
pub struct VoicePipelineConfig {
    pub codec: VoiceCodec,
    pub uplink_input_rate: u32,
    pub downlink_rate: u32,
    pub opus_bitrate: u32,
    pub enable_dsp: bool,
    pub vad_threshold_db: f64,
}

impl Default for VoicePipelineConfig {
    fn default() -> Self {
        Self {
            codec: VoiceCodec::Pcm,
            uplink_input_rate: HUB_UPLINK_SAMPLE_RATE,
            downlink_rate: HUB_DOWNLINK_SAMPLE_RATE,
            opus_bitrate: DEFAULT_OPUS_BITRATE_BPS,
            enable_dsp: false,
            vad_threshold_db: DEFAULT_VAD_THRESHOLD_DB,
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct VoiceSessionOpenedInfo {
    pub session_id: String,
    pub codec: String,
    pub uplink_input_rate: u32,
    pub uplink_output_rate: u32,
    pub downlink_rate: u32,
    pub opus_bitrate: u32,
    pub opus_frame_ms: u32,
    pub dsp_enabled: bool,
}

#[derive(Debug, Clone, PartialEq)]
pub struct PcmAnalysis {
    pub samples: u32,
    pub duration_ms: f64,
    pub rms: f64,
    pub peak: f64,
    pub db_fs: f64,
    pub is_speech: bool,
    pub clipped_samples: u32,
}

#[derive(Debug, Clone, PartialEq)]
pub struct VoiceUplinkResult {
    pub pcm16k: Vec<u8>,
    pub rms: f64,
    pub peak: f64,
    pub db_fs: f64,
    pub speech_active: bool,
    pub duration_ms: f64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct VoiceDownlinkResult {
    pub packets: Vec<Vec<u8>>,
    pub rms: f64,
    pub peak: f64,
    pub duration_ms: f64,
}

// ============================================================================
// Low-level PCM conversions & stateless metrics
// ============================================================================

pub fn pcm_le_to_f32(bytes: &[u8]) -> Vec<f32> {
    let sample_count = bytes.len() / 2;
    let mut out = Vec::with_capacity(sample_count);
    for chunk in bytes.chunks_exact(2) {
        let s = i16::from_le_bytes([chunk[0], chunk[1]]);
        out.push(f32::from(s) / 32768.0);
    }
    out
}

pub fn f32_to_pcm_le(samples: &[f32]) -> Vec<u8> {
    let mut out = Vec::with_capacity(samples.len() * 2);
    for &x in samples {
        let clamped = if x.is_finite() {
            x.clamp(-1.0, 1.0)
        } else {
            0.0
        };
        let scaled = (clamped * 32767.0).round().clamp(-32768.0, 32767.0) as i16;
        out.extend_from_slice(&scaled.to_le_bytes());
    }
    out
}

fn rms_peak_clipped_from_f32(samples: &[f32]) -> (f64, f64, u32) {
    if samples.is_empty() {
        return (0.0, 0.0, 0);
    }
    let mut sum_sq: f64 = 0.0;
    let mut peak: f64 = 0.0;
    let mut clipped: u32 = 0;
    for &s in samples {
        let v = f64::from(s);
        let a = v.abs();
        sum_sq += v * v;
        if a > peak {
            peak = a;
        }
        if a >= 0.999 {
            clipped += 1;
        }
    }
    let rms = (sum_sq / samples.len() as f64).sqrt();
    (rms, peak.min(1.0), clipped)
}

fn rms_to_dbfs(rms: f64) -> f64 {
    if rms <= 1e-6 {
        -120.0
    } else {
        (20.0 * rms.log10()).max(-120.0)
    }
}

pub fn pcm_analyze(pcm_le_bytes: &[u8], sample_rate: u32, vad_threshold_db: f64) -> PcmAnalysis {
    let safe_rate = sample_rate.clamp(8_000, 96_000);
    let samples_f32 = pcm_le_to_f32(pcm_le_bytes);
    let (rms, peak, clipped_samples) = rms_peak_clipped_from_f32(&samples_f32);
    let db_fs = rms_to_dbfs(rms);
    let samples = samples_f32.len() as u32;
    let duration_ms = (f64::from(samples) * 1000.0) / f64::from(safe_rate);
    PcmAnalysis {
        samples,
        duration_ms,
        rms,
        peak,
        db_fs,
        is_speech: db_fs >= vad_threshold_db,
        clipped_samples,
    }
}

// ============================================================================
// Streaming Catmull-Rom Cubic Resampler (zero boundary clicks)
// ============================================================================

struct StreamingResampler {
    in_rate: u32,
    out_rate: u32,
    step: f64,
    phase: f64,
    history: [f32; 4],
    initialized: bool,
}

impl StreamingResampler {
    fn new(in_rate: u32, out_rate: u32) -> Self {
        let safe_in = in_rate.clamp(8_000, 96_000);
        let safe_out = out_rate.clamp(8_000, 96_000);
        Self {
            in_rate: safe_in,
            out_rate: safe_out,
            step: f64::from(safe_in) / f64::from(safe_out),
            phase: 0.0,
            history: [0.0; 4],
            initialized: false,
        }
    }

    fn cubic_hermite(y0: f32, y1: f32, y2: f32, y3: f32, t: f32) -> f32 {
        let a0 = -0.5 * y0 + 1.5 * y1 - 1.5 * y2 + 0.5 * y3;
        let a1 = y0 - 2.5 * y1 + 2.0 * y2 - 0.5 * y3;
        let a2 = -0.5 * y0 + 0.5 * y2;
        let a3 = y1;
        ((a0 * t + a1) * t + a2) * t + a3
    }

    fn process(&mut self, input: &[f32]) -> Vec<f32> {
        if input.is_empty() {
            return Vec::new();
        }
        if self.in_rate == self.out_rate {
            return input.to_vec();
        }

        // Build contiguous padded view: [h0, h1, h2, h3, input...]
        // When first chunk arrives, seed history with first sample to avoid startup transient.
        if !self.initialized {
            self.history = [input[0]; 4];
            self.initialized = true;
            self.phase = 0.0;
        }

        let mut buf = Vec::with_capacity(4 + input.len() + 1);
        buf.extend_from_slice(&self.history);
        buf.extend_from_slice(input);
        let last = *input.last().unwrap_or(&0.0);
        buf.push(last);

        // We interpolate across logical input range [0, input.len()) where index `i` maps to `buf[i + 2]`.
        let est_out = ((input.len() as f64) / self.step).ceil() as usize + 2;
        let mut out = Vec::with_capacity(est_out);
        let limit = input.len() as f64;
        let mut pos = self.phase;

        while pos < limit {
            let idx = pos.floor() as usize;
            let frac = (pos - idx as f64) as f32;
            let base = idx + 2;
            let y0 = buf[base - 1];
            let y1 = buf[base];
            let y2 = buf[base + 1];
            let y3 = buf[(base + 2).min(buf.len() - 1)];
            out.push(Self::cubic_hermite(y0, y1, y2, y3, frac).clamp(-1.0, 1.0));
            pos += self.step;
        }

        self.phase = pos - limit;

        // Save last 4 samples before the extra trailing clamp sample for next chunk continuity.
        let tail_end = 4 + input.len();
        self.history
            .copy_from_slice(&buf[tail_end - 4..tail_end]);

        out
    }
}

pub fn pcm_resample(pcm_le_bytes: &[u8], from_rate: u32, to_rate: u32) -> Vec<u8> {
    if pcm_le_bytes.len() < 2 {
        return Vec::new();
    }
    if from_rate == to_rate {
        let even_len = pcm_le_bytes.len() & !1;
        return pcm_le_bytes[..even_len].to_vec();
    }
    let input = pcm_le_to_f32(pcm_le_bytes);
    let mut resampler = StreamingResampler::new(from_rate, to_rate);
    let resampled = resampler.process(&input);
    f32_to_pcm_le(&resampled)
}

// ============================================================================
// Stateful Uplink Mic DSP Chain (80Hz HPF + Noise-Aware AGC + Soft Limiter + VAD)
// ============================================================================

struct MicDspChain {
    sample_rate: f32,
    hp_r: f32,
    hp_prev_x: f32,
    hp_prev_y: f32,
    agc_gain: f32,
    env_rms: f32,
    vad_threshold_db: f64,
    hangover_remaining_ms: f32,
}

impl MicDspChain {
    fn new(sample_rate: u32, vad_threshold_db: f64) -> Self {
        let fs = sample_rate.max(8_000) as f32;
        let hp_cutoff_hz = 80.0_f32;
        let hp_r = (-2.0 * PI * hp_cutoff_hz / fs).exp();
        Self {
            sample_rate: fs,
            hp_r,
            hp_prev_x: 0.0,
            hp_prev_y: 0.0,
            agc_gain: 1.0,
            env_rms: 0.05,
            vad_threshold_db,
            hangover_remaining_ms: 0.0,
        }
    }

    fn update_vad(&mut self, db_fs: f64, duration_ms: f32) -> bool {
        if db_fs >= self.vad_threshold_db {
            self.hangover_remaining_ms = VAD_HANGOVER_MS;
            true
        } else if self.hangover_remaining_ms > 0.0 {
            self.hangover_remaining_ms = (self.hangover_remaining_ms - duration_ms).max(0.0);
            true
        } else {
            false
        }
    }

    fn process_in_place(&mut self, samples: &mut [f32]) {
        if samples.is_empty() {
            return;
        }
        // 1. 80 Hz DC-blocking high-pass filter
        for s in samples.iter_mut() {
            let x = *s;
            let y = x - self.hp_prev_x + self.hp_r * self.hp_prev_y;
            self.hp_prev_x = x;
            self.hp_prev_y = y;
            *s = y;
        }

        // 2. Noise-floor-aware smooth AGC + soft-knee limiter
        let (frame_rms, _, _) = rms_peak_clipped_from_f32(samples);
        let rms_f32 = frame_rms as f32;
        let noise_gate_floor = 0.004_f32; // ~ -48 dBFS
        let target_rms = 0.14_f32; // ~ -17 dBFS comfortable speech loudness

        let desired_gain = if rms_f32 > noise_gate_floor {
            let alpha = if rms_f32 > self.env_rms { 0.35 } else { 0.08 };
            self.env_rms = self.env_rms + alpha * (rms_f32 - self.env_rms);
            (target_rms / self.env_rms.max(noise_gate_floor)).clamp(0.5, 4.0)
        } else {
            // Gently decay gain back toward unity during silence so room noise is never pumped
            1.0
        };

        let n = samples.len() as f32;
        let chunk_sec = n / self.sample_rate;
        let gain_alpha = if desired_gain < self.agc_gain {
            // Fast attack on loud transients
            (chunk_sec / 0.025).clamp(0.05, 0.75)
        } else {
            // Smooth release
            (chunk_sec / 0.25).clamp(0.02, 0.25)
        };
        let target_next_gain = self.agc_gain + gain_alpha * (desired_gain - self.agc_gain);
        let gain_step = (target_next_gain - self.agc_gain) / n;

        let mut g = self.agc_gain;
        for s in samples.iter_mut() {
            g += gain_step;
            let amplified = *s * g;
            // Soft-knee limiter above 0.85 prevents harsh hard-clipping artifacts
            let abs = amplified.abs();
            *s = if abs > 0.85 {
                let excess = (abs - 0.85) / 0.15;
                amplified.signum() * (0.85 + 0.15 * excess.tanh())
            } else {
                amplified
            };
        }
        self.agc_gain = target_next_gain;
    }
}

// ============================================================================
// Stateless Opus Single-Frame Helpers
// ============================================================================

fn validate_opus_sample_rate(rate: u32) -> Result<i32, String> {
    match rate {
        8_000 | 12_000 | 16_000 | 24_000 | 48_000 => Ok(rate as i32),
        _ => Err(format!(
            "unsupported Opus sample rate {rate} (expected 8000/12000/16000/24000/48000)"
        )),
    }
}

fn new_voip_opus_encoder(sample_rate: u32, bitrate_bps: u32) -> Result<OpusEncoder, String> {
    let rate = validate_opus_sample_rate(sample_rate)?;
    let mut enc = OpusEncoder::new(rate, 1, Application::Voip)
        .map_err(|e| format!("OpusEncoder init failed: {e:?}"))?;
    enc.bitrate_bps = bitrate_bps.clamp(6_000, 128_000) as i32;
    enc.complexity = 6;
    enc.lsb_depth = 16;
    enc.signal_type = Some(SignalType::Voice);
    enc.use_inband_fec = true;
    enc.packet_loss_perc = 5;
    enc.max_bandwidth = match sample_rate {
        8_000 => Bandwidth::Narrowband,
        12_000 => Bandwidth::Mediumband,
        16_000 => Bandwidth::Wideband,
        24_000 => Bandwidth::Superwideband,
        _ => Bandwidth::Fullband,
    };
    Ok(enc)
}

pub fn opus_encode_frame(
    pcm_le_bytes: &[u8],
    sample_rate: u32,
    bitrate_bps: u32,
) -> Result<Vec<u8>, String> {
    let pcm = pcm_le_to_f32(pcm_le_bytes);
    if pcm.is_empty() {
        return Err("empty PCM frame".to_string());
    }
    let mut enc = new_voip_opus_encoder(sample_rate, bitrate_bps)?;
    let mut packet = vec![0u8; MAX_OPUS_PACKET_BYTES];
    let len = enc
        .encode(&pcm, pcm.len(), &mut packet)
        .map_err(|e| format!("Opus encode failed: {e:?}"))?;
    packet.truncate(len);
    Ok(packet)
}

pub fn opus_decode_frame(opus_bytes: &[u8], sample_rate: u32) -> Result<Vec<u8>, String> {
    let rate = validate_opus_sample_rate(sample_rate)?;
    let mut dec = OpusDecoder::new(rate, 1)
        .map_err(|e| format!("OpusDecoder init failed: {e:?}"))?;
    let max_samples = if opus_bytes.is_empty() {
        (sample_rate as usize * OPUS_FRAME_MS as usize) / 1000
    } else {
        (sample_rate as usize * 120) / 1000
    };
    let mut out_f32 = vec![0.0_f32; max_samples];
    let decoded = dec
        .decode(opus_bytes, max_samples, &mut out_f32)
        .map_err(|e| format!("Opus decode failed: {e:?}"))?;
    Ok(f32_to_pcm_le(&out_f32[..decoded]))
}

// ============================================================================
// Stateful Real-Time Voice Pipeline Manager (per WebSocket voice call session)
// ============================================================================

struct ActiveVoiceSession {
    codec: VoiceCodec,
    enable_dsp: bool,
    downlink_rate: u32,
    opus_bitrate: u32,
    downlink_frame_samples: usize,
    uplink_resampler: StreamingResampler,
    uplink_dsp: MicDspChain,
    uplink_opus_dec: Option<OpusDecoder>,
    downlink_opus_enc: Option<OpusEncoder>,
    downlink_pcm_acc: Vec<f32>,
    opus_scratch_out: Vec<u8>,
    opus_scratch_dec: Vec<f32>,
}

impl ActiveVoiceSession {
    fn new(cfg: &VoicePipelineConfig) -> Result<Self, String> {
        let uplink_in = cfg.uplink_input_rate.clamp(8_000, 96_000);
        let downlink_rate = match cfg.codec {
            VoiceCodec::Opus => {
                validate_opus_sample_rate(cfg.downlink_rate)?;
                cfg.downlink_rate
            }
            VoiceCodec::Pcm => cfg.downlink_rate.clamp(8_000, 96_000),
        };
        let opus_bitrate = cfg.opus_bitrate.clamp(8_000, 64_000);

        let (uplink_opus_dec, downlink_opus_enc) = if cfg.codec == VoiceCodec::Opus {
            let dec = OpusDecoder::new(HUB_UPLINK_SAMPLE_RATE as i32, 1)
                .map_err(|e| format!("Opus uplink decoder init failed: {e:?}"))?;
            let enc = new_voip_opus_encoder(downlink_rate, opus_bitrate)?;
            (Some(dec), Some(enc))
        } else {
            (None, None)
        };

        let downlink_frame_samples = (downlink_rate as usize * OPUS_FRAME_MS as usize) / 1000;
        let max_uplink_dec_samples = (HUB_UPLINK_SAMPLE_RATE as usize * 120) / 1000;

        Ok(Self {
            codec: cfg.codec,
            enable_dsp: cfg.enable_dsp,
            downlink_rate,
            opus_bitrate,
            downlink_frame_samples,
            uplink_resampler: StreamingResampler::new(uplink_in, HUB_UPLINK_SAMPLE_RATE),
            uplink_dsp: MicDspChain::new(HUB_UPLINK_SAMPLE_RATE, cfg.vad_threshold_db),
            uplink_opus_dec,
            downlink_opus_enc,
            downlink_pcm_acc: Vec::with_capacity(downlink_frame_samples * 4),
            opus_scratch_out: vec![0u8; MAX_OPUS_PACKET_BYTES],
            opus_scratch_dec: vec![0.0_f32; max_uplink_dec_samples],
        })
    }

    fn process_uplink(&mut self, incoming: &[u8]) -> Result<VoiceUplinkResult, String> {
        let mut samples_16k = match self.codec {
            VoiceCodec::Opus => {
                let dec = self
                    .uplink_opus_dec
                    .as_mut()
                    .ok_or_else(|| "missing Opus uplink decoder".to_string())?;
                let target_max = if incoming.is_empty() {
                    (HUB_UPLINK_SAMPLE_RATE as usize * OPUS_FRAME_MS as usize) / 1000
                } else {
                    self.opus_scratch_dec.len()
                };
                let decoded = dec
                    .decode(incoming, target_max, &mut self.opus_scratch_dec)
                    .map_err(|e| format!("Opus uplink decode failed: {e:?}"))?;
                self.opus_scratch_dec[..decoded].to_vec()
            }
            VoiceCodec::Pcm => {
                if incoming.len() < 2 {
                    return Ok(VoiceUplinkResult {
                        pcm16k: Vec::new(),
                        rms: 0.0,
                        peak: 0.0,
                        db_fs: -120.0,
                        speech_active: false,
                        duration_ms: 0.0,
                    });
                }
                let raw_f32 = pcm_le_to_f32(incoming);
                if self.uplink_resampler.in_rate != HUB_UPLINK_SAMPLE_RATE {
                    self.uplink_resampler.process(&raw_f32)
                } else {
                    raw_f32
                }
            }
        };

        if self.enable_dsp {
            self.uplink_dsp.process_in_place(&mut samples_16k);
        }

        let (rms, peak, _) = rms_peak_clipped_from_f32(&samples_16k);
        let db_fs = rms_to_dbfs(rms);
        let duration_ms =
            (samples_16k.len() as f64 * 1000.0) / f64::from(HUB_UPLINK_SAMPLE_RATE);
        let speech_active = self.uplink_dsp.update_vad(db_fs, duration_ms as f32);

        // Preserve bit-exact bytes when PCM pass-through has neither resampling nor DSP active
        let pcm16k = if self.codec == VoiceCodec::Pcm
            && !self.enable_dsp
            && self.uplink_resampler.in_rate == HUB_UPLINK_SAMPLE_RATE
        {
            let even_len = incoming.len() & !1;
            incoming[..even_len].to_vec()
        } else {
            f32_to_pcm_le(&samples_16k)
        };

        Ok(VoiceUplinkResult {
            pcm16k,
            rms,
            peak,
            db_fs,
            speech_active,
            duration_ms,
        })
    }

    fn process_downlink(&mut self, pcm_bytes: &[u8]) -> Result<VoiceDownlinkResult, String> {
        if pcm_bytes.len() < 2 {
            return Ok(VoiceDownlinkResult {
                packets: Vec::new(),
                rms: 0.0,
                peak: 0.0,
                duration_ms: 0.0,
            });
        }
        let samples = pcm_le_to_f32(pcm_bytes);
        let (rms, peak, _) = rms_peak_clipped_from_f32(&samples);
        let duration_ms = (samples.len() as f64 * 1000.0) / f64::from(self.downlink_rate);

        if self.codec == VoiceCodec::Pcm {
            let even_len = pcm_bytes.len() & !1;
            return Ok(VoiceDownlinkResult {
                packets: vec![pcm_bytes[..even_len].to_vec()],
                rms,
                peak,
                duration_ms,
            });
        }

        self.downlink_pcm_acc.extend_from_slice(&samples);
        let enc = self
            .downlink_opus_enc
            .as_mut()
            .ok_or_else(|| "missing Opus downlink encoder".to_string())?;

        let frame_len = self.downlink_frame_samples;
        let mut packets = Vec::new();
        let mut offset = 0usize;
        while offset + frame_len <= self.downlink_pcm_acc.len() {
            let slice = &self.downlink_pcm_acc[offset..offset + frame_len];
            let encoded_len = enc
                .encode(slice, frame_len, &mut self.opus_scratch_out)
                .map_err(|e| format!("Opus downlink encode failed: {e:?}"))?;
            packets.push(self.opus_scratch_out[..encoded_len].to_vec());
            offset += frame_len;
        }
        if offset > 0 {
            self.downlink_pcm_acc.drain(..offset);
        }

        Ok(VoiceDownlinkResult {
            packets,
            rms,
            peak,
            duration_ms,
        })
    }

    fn reset_downlink(&mut self) {
        self.downlink_pcm_acc.clear();
        if self.codec == VoiceCodec::Opus {
            if let Ok(fresh) = new_voip_opus_encoder(self.downlink_rate, self.opus_bitrate) {
                self.downlink_opus_enc = Some(fresh);
            }
        }
    }

    fn flush_downlink(&mut self) -> Result<Vec<Vec<u8>>, String> {
        if self.codec != VoiceCodec::Opus || self.downlink_pcm_acc.is_empty() {
            self.downlink_pcm_acc.clear();
            return Ok(Vec::new());
        }
        let frame_len = self.downlink_frame_samples;
        let mut padded = std::mem::take(&mut self.downlink_pcm_acc);
        padded.resize(frame_len, 0.0);
        let enc = self
            .downlink_opus_enc
            .as_mut()
            .ok_or_else(|| "missing Opus downlink encoder".to_string())?;
        let encoded_len = enc
            .encode(&padded, frame_len, &mut self.opus_scratch_out)
            .map_err(|e| format!("Opus flush encode failed: {e:?}"))?;
        Ok(vec![self.opus_scratch_out[..encoded_len].to_vec()])
    }
}

pub struct VoicePipelineManager {
    next_id: AtomicU64,
    sessions: Mutex<HashMap<String, ActiveVoiceSession>>,
}

impl VoicePipelineManager {
    pub fn new() -> Self {
        Self {
            next_id: AtomicU64::new(1),
            sessions: Mutex::new(HashMap::new()),
        }
    }

    pub fn open(&self, config: VoicePipelineConfig) -> Result<VoiceSessionOpenedInfo, String> {
        let session = ActiveVoiceSession::new(&config)?;
        let seq = self.next_id.fetch_add(1, Ordering::Relaxed);
        let session_id = format!("vsp_{seq}");
        let info = VoiceSessionOpenedInfo {
            session_id: session_id.clone(),
            codec: session.codec.as_str().to_string(),
            uplink_input_rate: session.uplink_resampler.in_rate,
            uplink_output_rate: HUB_UPLINK_SAMPLE_RATE,
            downlink_rate: session.downlink_rate,
            opus_bitrate: session.opus_bitrate,
            opus_frame_ms: OPUS_FRAME_MS,
            dsp_enabled: session.enable_dsp,
        };
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        guard.insert(session_id, session);
        Ok(info)
    }

    pub fn process_uplink(
        &self,
        session_id: &str,
        incoming: &[u8],
    ) -> Result<VoiceUplinkResult, String> {
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        let session = guard
            .get_mut(session_id)
            .ok_or_else(|| format!("unknown voice session {session_id}"))?;
        session.process_uplink(incoming)
    }

    pub fn process_downlink(
        &self,
        session_id: &str,
        pcm_bytes: &[u8],
    ) -> Result<VoiceDownlinkResult, String> {
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        let session = guard
            .get_mut(session_id)
            .ok_or_else(|| format!("unknown voice session {session_id}"))?;
        session.process_downlink(pcm_bytes)
    }

    pub fn reset_downlink(&self, session_id: &str) -> bool {
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        let Some(session) = guard.get_mut(session_id) else {
            return false;
        };
        session.reset_downlink();
        true
    }

    pub fn flush_downlink(&self, session_id: &str) -> Result<Vec<Vec<u8>>, String> {
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        let session = guard
            .get_mut(session_id)
            .ok_or_else(|| format!("unknown voice session {session_id}"))?;
        session.flush_downlink()
    }

    pub fn close(&self, session_id: &str) -> bool {
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        guard.remove(session_id).is_some()
    }

    pub fn dispose_all(&self) -> usize {
        let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        let count = guard.len();
        guard.clear();
        count
    }

    pub fn active_count(&self) -> usize {
        let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        guard.len()
    }
}

impl Default for VoicePipelineManager {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn synth_sine_pcm_le(freq_hz: f32, sample_rate: u32, samples: usize, amp: f32, dc: f32) -> Vec<u8> {
        let mut f = Vec::with_capacity(samples);
        for i in 0..samples {
            let t = i as f32 / sample_rate as f32;
            f.push((dc + amp * (2.0 * PI * freq_hz * t).sin()).clamp(-1.0, 1.0));
        }
        f32_to_pcm_le(&f)
    }

    #[test]
    fn pcm_analyze_measures_rms_peak_vad_and_clipping() {
        let silence = vec![0u8; 640]; // 20ms @ 16kHz
        let s = pcm_analyze(&silence, 16_000, DEFAULT_VAD_THRESHOLD_DB);
        assert_eq!(s.samples, 320);
        assert!((s.duration_ms - 20.0).abs() < 0.01);
        assert!(!s.is_speech);
        assert_eq!(s.clipped_samples, 0);

        let tone = synth_sine_pcm_le(440.0, 16_000, 320, 0.5, 0.0);
        let a = pcm_analyze(&tone, 16_000, DEFAULT_VAD_THRESHOLD_DB);
        assert!(a.is_speech);
        assert!((a.rms - 0.5 / 2.0_f64.sqrt()).abs() < 0.02);
        assert!((a.peak - 0.5).abs() < 0.02);
    }

    #[test]
    fn cubic_resampler_converts_48k_and_44k1_to_16k_preserving_energy_and_length() {
        let pcm48 = synth_sine_pcm_le(440.0, 48_000, 960, 0.4, 0.0); // 20ms @ 48kHz
        let pcm16 = pcm_resample(&pcm48, 48_000, 16_000);
        assert_eq!(pcm16.len(), 320 * 2); // 20ms @ 16kHz
        let analysis = pcm_analyze(&pcm16, 16_000, DEFAULT_VAD_THRESHOLD_DB);
        assert!((analysis.rms - 0.4 / 2.0_f64.sqrt()).abs() < 0.04);

        let pcm44 = synth_sine_pcm_le(440.0, 44_100, 4410, 0.35, 0.0); // 100ms @ 44.1kHz
        let pcm16_from_44 = pcm_resample(&pcm44, 44_100, 16_000);
        let out_samples = pcm16_from_44.len() / 2;
        assert!((1598..=1602).contains(&out_samples));
    }

    #[test]
    fn mic_dsp_removes_dc_offset_boosts_quiet_speech_and_holds_vad_hangover() {
        let mgr = VoicePipelineManager::new();
        let opened = mgr
            .open(VoicePipelineConfig {
                codec: VoiceCodec::Pcm,
                uplink_input_rate: 16_000,
                downlink_rate: 24_000,
                opus_bitrate: 24_000,
                enable_dsp: true,
                vad_threshold_db: -42.0,
            })
            .unwrap();

        // Feed quiet speech with strong +0.4 DC bias across several 20ms frames
        let quiet_dc = synth_sine_pcm_le(500.0, 16_000, 320, 0.04, 0.4);
        let mut last = None;
        for _ in 0..10 {
            last = Some(mgr.process_uplink(&opened.session_id, &quiet_dc).unwrap());
        }
        let processed = last.unwrap();
        assert!(processed.speech_active);
        let out_f32 = pcm_le_to_f32(&processed.pcm16k);
        let mean: f32 = out_f32.iter().sum::<f32>() / out_f32.len() as f32;
        assert!(mean.abs() < 0.05, "DC offset should be attenuated, got mean={mean}");
        // Quiet 0.04 amplitude (~0.028 RMS) should be lifted by AGC
        assert!(processed.rms > 0.04, "AGC should boost quiet voice, got rms={}", processed.rms);

        // Immediately following silence frame stays speech_active due to 240ms hangover
        let silence = vec![0u8; 640];
        let hang = mgr.process_uplink(&opened.session_id, &silence).unwrap();
        assert!(hang.speech_active);

        // After > 240ms of silence, hangover expires
        let mut final_sil = hang;
        for _ in 0..15 {
            final_sil = mgr.process_uplink(&opened.session_id, &silence).unwrap();
        }
        assert!(!final_sil.speech_active);

        assert!(mgr.close(&opened.session_id));
        assert_eq!(mgr.active_count(), 0);
    }

    #[test]
    fn opus_roundtrip_and_full_voice_pipeline_compress_and_reset_on_barge_in() {
        // 1. Stateless 16kHz & 24kHz Opus roundtrip (20ms frames)
        let pcm16 = synth_sine_pcm_le(440.0, 16_000, 320, 0.5, 0.0); // 640 raw bytes
        let opus16 = opus_encode_frame(&pcm16, 16_000, 20_000).expect("encode 16k");
        assert!(
            opus16.len() < 120,
            "20ms @ 20kbps Opus should be << 640 bytes, got {}",
            opus16.len()
        );
        let dec16 = opus_decode_frame(&opus16, 16_000).expect("decode 16k");
        assert_eq!(dec16.len(), 640);

        // PLC on empty packet succeeds without panic; malformed packet (code 3 with M=0) returns Err
        let plc = opus_decode_frame(&[], 16_000).expect("plc");
        assert_eq!(plc.len(), 640);
        assert!(opus_decode_frame(&[0x03, 0x00], 16_000).is_err());

        // 2. Stateful Opus pipeline: uplink Opus -> 16k PCM; downlink 24k PCM -> 20ms (480-sample) Opus frames
        let mgr = VoicePipelineManager::new();
        let opened = mgr
            .open(VoicePipelineConfig {
                codec: VoiceCodec::Opus,
                uplink_input_rate: 16_000,
                downlink_rate: 24_000,
                opus_bitrate: 24_000,
                enable_dsp: false,
                vad_threshold_db: -42.0,
            })
            .expect("open opus session");
        assert_eq!(mgr.active_count(), 1);

        let up = mgr.process_uplink(&opened.session_id, &opus16).expect("uplink");
        assert_eq!(up.pcm16k.len(), 640);
        assert!((up.duration_ms - 20.0).abs() < 0.01);

        // Feed two 300-sample (12.5ms) 24kHz chunks = 600 samples -> emits 1x 480-sample Opus packet + buffers 120
        let chunk300 = synth_sine_pcm_le(660.0, 24_000, 300, 0.45, 0.0);
        let d1 = mgr.process_downlink(&opened.session_id, &chunk300).expect("d1");
        assert_eq!(d1.packets.len(), 0);
        let d2 = mgr.process_downlink(&opened.session_id, &chunk300).expect("d2");
        assert_eq!(d2.packets.len(), 1);
        assert!(
            d2.packets[0].len() < 140,
            "20ms 24kHz Opus packet should compress 960 PCM bytes -> <140 bytes, got {}",
            d2.packets[0].len()
        );
        let dec24 = opus_decode_frame(&d2.packets[0], 24_000).expect("decode 24k");
        assert_eq!(dec24.len(), 480 * 2);

        // Barge-in reset clears the buffered 120 samples so flush yields 0 packets
        assert!(mgr.reset_downlink(&opened.session_id));
        let after_reset_flush = mgr.flush_downlink(&opened.session_id).expect("flush");
        assert!(after_reset_flush.is_empty());

        // Feed partial chunk then flush -> pads to 1 Opus packet
        let _ = mgr.process_downlink(&opened.session_id, &chunk300).expect("d3");
        let flushed = mgr.flush_downlink(&opened.session_id).expect("flush partial");
        assert_eq!(flushed.len(), 1);

        assert_eq!(mgr.dispose_all(), 1);
        assert_eq!(mgr.active_count(), 0);
    }
}
