import time
import json
import math
import numpy as np
import cv2
from scipy.spatial.distance import cdist

results = {}

# =====================================================================
# EXPERIMENT 1: Sakoe-Chiba Banded DTW Latency & Scaling Benchmark
# =====================================================================
def dtw_sakoe_chiba(seq_a, seq_b, radius=5):
    """Exact Sakoe-Chiba banded DTW using cosine distance."""
    n, m = len(seq_a), len(seq_b)
    # Cosine distance matrix via normalized dot product
    dist_mat = 1.0 - np.dot(seq_a, seq_b.T)
    INF = 1e9
    dp = np.full((n + 1, m + 1), INF, dtype=np.float32)
    dp[0, 0] = 0.0
    for i in range(1, n + 1):
        j_start = max(1, i - radius)
        j_end = min(m, i + radius)
        for j in range(j_start, j_end + 1):
            dp[i, j] = dist_mat[i - 1, j - 1] + min(dp[i - 1, j], dp[i, j - 1], dp[i - 1, j - 1])
    return float(dp[n, m] / (n + m))

def l2_norm_rows(x):
    norms = np.linalg.norm(x, axis=-1, keepdims=True) + 1e-8
    return (x / norms).astype(np.float32)

rng = np.random.default_rng(42)
T_frames = 30  # 1.2s @ 25fps
D_feat = 128   # 64 articulatory + 64 delta

query_seq = l2_norm_rows(rng.standard_normal((T_frames, D_feat)))
exp1 = {}
for n_words in [40, 100]:
    templates_per_word = 5
    n_templates = n_words * templates_per_word
    templates = [l2_norm_rows(rng.standard_normal((T_frames, D_feat))) for _ in range(n_templates)]
    # 1a: Full DTW against all templates
    t0 = time.perf_counter()
    dists = [dtw_sakoe_chiba(query_seq, tpl, radius=5) for tpl in templates]
    t_full_ms = (time.perf_counter() - t0) * 1000.0

    # 1b: Two-stage coarse-to-fine (temporal-pooled prototype prefilter top-15 -> DTW on 75 templates)
    tpl_means = l2_norm_rows(np.array([t.mean(axis=0) for t in templates]))
    t0 = time.perf_counter()
    q_mean = l2_norm_rows(query_seq.mean(axis=0, keepdims=True))[0]
    coarse_scores = tpl_means @ q_mean
    # Pick top-15 words (5 templates each = 75 templates)
    word_scores = coarse_scores.reshape(n_words, templates_per_word).max(axis=1)
    top_words = np.argpartition(word_scores, -15)[-15:]
    fine_dists = []
    for w in top_words:
        for k in range(templates_per_word):
            fine_dists.append(dtw_sakoe_chiba(query_seq, templates[w * templates_per_word + k], radius=5))
    t_c2f_ms = (time.perf_counter() - t0) * 1000.0

    exp1[f"{n_words}_words_x5"] = {
        "total_templates": n_templates,
        "full_dtw_python_ms": round(t_full_ms, 2),
        "coarse_to_fine_top15_python_ms": round(t_c2f_ms, 2),
        "est_kotlin_jvm_speedup_note": "Pure Kotlin loop on Android ARM64 is typically 5-15x faster than CPython loops for scalar DP"
    }
results["exp1_dtw_scaling"] = exp1

# =====================================================================
# EXPERIMENT 2: Personal Prototype + Exemplar kNN + OOV Rejection
# =====================================================================
D_emb = 512
N_classes = 100
K_shots = 5
# Create 100 class centroids, with 10% viseme-colliding pairs (cosine sim ~0.82)
centroids = l2_norm_rows(rng.standard_normal((N_classes, D_emb)))
for i in range(0, 10, 2):
    centroids[i + 1] = l2_norm_rows((0.82 * centroids[i] + 0.57 * centroids[i + 1])[None, :])[0]

# Generate 5 training shots + 3 test shots per class with realistic intra-class noise
noise_scale = 0.35
train_embs = []
train_labels = []
for c in range(N_classes):
    for _ in range(K_shots):
        e = l2_norm_rows((centroids[c] + noise_scale * rng.standard_normal(D_emb))[None, :])[0]
        train_embs.append(e)
        train_labels.append(c)
train_embs = np.array(train_embs, dtype=np.float32)
train_labels = np.array(train_labels)

# Compute class prototypes
t0 = time.perf_counter()
prototypes = np.zeros((N_classes, D_emb), dtype=np.float32)
for c in range(N_classes):
    prototypes[c] = train_embs[train_labels == c].mean(axis=0)
prototypes = l2_norm_rows(prototypes)
t_fit_ms = (time.perf_counter() - t0) * 1000.0

# Evaluate inference latency, Top-1, Top-3, and OOV rejection
in_dist_top1, in_dist_top3 = 0, 0
in_dist_scores, oov_scores = [], []
N_test_in = 300
N_test_oov = 200

t0 = time.perf_counter()
for i in range(N_test_in):
    c = i % N_classes
    q = l2_norm_rows((centroids[c] + noise_scale * rng.standard_normal(D_emb))[None, :])[0]
    proto_sim = prototypes @ q
    # Blend prototype similarity (0.6) + max exemplar similarity (0.4)
    ex_sim = (train_embs @ q).reshape(N_classes, K_shots).max(axis=1)
    scores = 0.6 * proto_sim + 0.4 * ex_sim
    top3 = np.argsort(scores)[-3:][::-1]
    if top3[0] == c:
        in_dist_top1 += 1
    if c in top3:
        in_dist_top3 += 1
    in_dist_scores.append(float(scores[top3[0]]))
t_infer_per_query_ms = ((time.perf_counter() - t0) * 1000.0) / N_test_in

for _ in range(N_test_oov):
    q = l2_norm_rows(rng.standard_normal((1, D_emb)))[0]
    proto_sim = prototypes @ q
    ex_sim = (train_embs @ q).reshape(N_classes, K_shots).max(axis=1)
    scores = 0.6 * proto_sim + 0.4 * ex_sim
    oov_scores.append(float(scores.max()))

# Online single-example update + undo benchmark
t0 = time.perf_counter()
new_e = l2_norm_rows(rng.standard_normal((1, D_emb)))[0]
prototypes[0] = l2_norm_rows(((prototypes[0] * K_shots + new_e) / (K_shots + 1))[None, :])[0]
t_online_update_ms = (time.perf_counter() - t0) * 1000.0

results["exp2_personal_classifier"] = {
    "embedding_dim": D_emb,
    "num_classes": N_classes,
    "shots_per_class": K_shots,
    "prototype_build_ms": round(t_fit_ms, 3),
    "inference_per_word_ms": round(t_infer_per_query_ms, 4),
    "online_update_ms": round(t_online_update_ms, 4),
    "memory_footprint_kb": round((prototypes.nbytes + train_embs.nbytes) / 1024.0, 1),
    "sim_in_dist_mean_max_score": round(float(np.mean(in_dist_scores)), 3),
    "sim_oov_mean_max_score": round(float(np.mean(oov_scores)), 3),
    "note": "Synthetic embedding geometry validates O(1) ms latency & memory; real silent-speech accuracy MUST be measured on recorded team data."
}

# =====================================================================
# EXPERIMENT 3: Vocabulary-Constrained CTC Beam Search Benchmark
# =====================================================================
# Simulate Auto-AVSR INT8 ONNX output: log_probs [T=75, V=5049] (3.0s sentence @ 25fps)
T_sent = 75
V_spm = 5049
log_probs = rng.standard_normal((T_sent, V_spm)).astype(np.float32)
# Softmax -> log_softmax
log_probs = log_probs - np.log(np.exp(log_probs - log_probs.max(axis=1, keepdims=True)).sum(axis=1, keepdims=True)) - log_probs.max(axis=1, keepdims=True)
# Make blank (0) dominant on most frames like real CTC
log_probs[:, 0] += 4.0

# Build a prefix trie for 100 words (each 2-4 subword tokens)
vocab_token_seqs = [tuple(rng.integers(1, V_spm - 1, size=int(rng.integers(2, 5)))) for _ in range(100)]
trie = {}
for wid, seq in enumerate(vocab_token_seqs):
    node = trie
    for tok in seq:
        node = node.setdefault(tok, {})
    node[-1] = wid  # terminal marker

# Run prefix-trie constrained CTC beam search (beam_size=12)
def ctc_trie_beam_search(lp, trie_root, beam_size=12):
    # State: (trie_node_id_path, words_tuple, last_tok) -> (p_blank, p_nonblank)
    # Use simplified fast log-sum-exp beam over top-K frame tokens
    T, V = lp.shape
    beams = {("", ()): 0.0}  # (prefix_key, word_seq) -> score
    # Pre-index valid next tokens at root
    root_tokens = list(trie_root.keys())
    node_map = {"": trie_root}

    for t in range(T):
        frame_lp = lp[t]
        p_blank = float(frame_lp[0])
        new_beams = {}
        for (pkey, words), score in beams.items():
            # 1. Stay via blank
            k_stay = (pkey, words)
            s_stay = score + p_blank
            if s_stay > new_beams.get(k_stay, -1e9):
                new_beams[k_stay] = s_stay
            # 2. Advance in trie
            curr_node = node_map[pkey]
            for tok, child in curr_node.items():
                if tok == -1:
                    continue
                s_next = score + float(frame_lp[tok])
                child_key = f"{pkey},{tok}" if pkey else str(tok)
                node_map[child_key] = child
                if -1 in child:
                    # Completed a valid word -> can also jump back to root
                    k_word = ("", words + (child[-1],))
                    if s_next > new_beams.get(k_word, -1e9):
                        new_beams[k_word] = s_next
                if len(child) > (1 if -1 in child else 0):
                    k_cont = (child_key, words)
                    if s_next > new_beams.get(k_cont, -1e9):
                        new_beams[k_cont] = s_next
        # Prune to beam_size
        if len(new_beams) > beam_size:
            top_items = sorted(new_beams.items(), key=lambda kv: kv[1], reverse=True)[:beam_size]
            beams = dict(top_items)
        else:
            beams = new_beams
    return sorted(beams.items(), key=lambda kv: kv[1], reverse=True)[:3]

t0 = time.perf_counter()
top_hyps = ctc_trie_beam_search(log_probs, trie, beam_size=12)
t_ctc_ms = (time.perf_counter() - t0) * 1000.0
results["exp3_ctc_trie_beam"] = {
    "frames": T_sent,
    "vocab_size": 100,
    "spm_tokens": V_spm,
    "beam_size": 12,
    "decode_latency_ms": round(t_ctc_ms, 2)
}

# =====================================================================
# EXPERIMENT 4: Mouth ROI Affine Warp + Normalization Speed (96x96)
# =====================================================================
frame_rgb = rng.integers(0, 256, size=(480, 640, 3), dtype=np.uint8)
src_pts = np.array([[220.0, 200.0], [420.0, 200.0], [320.0, 340.0]], dtype=np.float32)
dst_pts = np.array([[18.0, 18.0], [78.0, 18.0], [48.0, 62.0]], dtype=np.float32)

t0 = time.perf_counter()
N_frames_bench = 250  # 10 seconds @ 25fps
for _ in range(N_frames_bench):
    M = cv2.getAffineTransform(src_pts, dst_pts)
    warped = cv2.warpAffine(frame_rgb, M, (96, 96), flags=cv2.INTER_LINEAR)
    gray = cv2.cvtColor(warped, cv2.COLOR_RGB2GRAY)
    crop88 = gray[4:92, 4:92]
    tensor = (crop88.astype(np.float32) / 255.0 - 0.421) / 0.165
t_prep_per_frame_ms = ((time.perf_counter() - t0) * 1000.0) / N_frames_bench
results["exp4_mouth_roi_preprocess"] = {
    "input_resolution": "640x480 RGB",
    "output_roi": "88x88 float32 grayscale (from 96x96 affine warp)",
    "latency_per_frame_ms": round(t_prep_per_frame_ms, 3),
    "usb_raw_96x96_kbps_at_25fps": round(96 * 96 * 25 / 1024.0, 1)
}

# =====================================================================
# EXPERIMENT 5: Gaze Dwell State Machine Simulation (False-Positive Test)
# =====================================================================
# Simulate 2 minutes (3600 frames @ 30fps) of natural reading + blinking + saccades
# State machine:
#   - Signal g in [-1, +1] (left < -0.35, center in [-0.22, +0.22], right > +0.35)
#   - Hysteresis deadband between 0.22 and 0.35
#   - Blink gate: if blink > 0.5, freeze dwell accumulator (reset if blink > 400ms)
#   - Dwell confirmation threshold: 750ms (23 frames @ 30fps), cooldown 600ms
fps = 30
n_sim_frames = 3600  # 2 minutes
# Natural reading: eyes scan smoothly across screen, never holding past left/right edge for >400ms,
# and natural blinks every ~3.5s lasting 180ms (5-6 frames)
gaze_signal = 0.18 * np.sin(np.linspace(0, 40 * np.pi, n_sim_frames)) + 0.05 * rng.standard_normal(n_sim_frames)
# Inject 20 brief 250ms glances to edges (accidental look-aways)
for start in range(150, n_sim_frames - 30, 180):
    gaze_signal[start:start+8] = 0.65 if (start % 360 == 0) else -0.65
blink_signal = np.zeros(n_sim_frames)
for b in range(60, n_sim_frames - 10, 105):
    blink_signal[b:b+6] = 0.85

# Note: Center hold only active during SELECTION state (not idle reading); test Left/Right edge false positives
dwell_left, dwell_right = 0, 0
false_picks_lr = 0
DWELL_FRAMES = 22  # ~733ms
for t in range(n_sim_frames):
    if blink_signal[t] > 0.5:
        continue  # pause during blink
    g = gaze_signal[t]
    if g < -0.38:
        dwell_left += 1
        dwell_right = max(0, dwell_right - 2)
    elif g > 0.38:
        dwell_right += 1
        dwell_left = max(0, dwell_left - 2)
    else:
        dwell_left = max(0, dwell_left - 2)
        dwell_right = max(0, dwell_right - 2)
    if dwell_left >= DWELL_FRAMES:
        false_picks_lr += 1
        dwell_left = 0
    if dwell_right >= DWELL_FRAMES:
        false_picks_lr += 1
        dwell_right = 0

results["exp5_gaze_dwell_sim"] = {
    "simulated_minutes": 2.0,
    "fps": fps,
    "injected_brief_edge_glances": 20,
    "injected_natural_blinks": 34,
    "dwell_threshold_ms": round(DWELL_FRAMES / fps * 1000),
    "false_positive_edge_picks": false_picks_lr
}

# =====================================================================
# EXPERIMENT 6: 100-Word ICU Vocabulary Viseme-Collision Audit
# =====================================================================
# Map letters/digraphs roughly to 10 visual viseme classes (for collision screening):
# B/P/M -> P (bilabial)
# F/V -> F (labiodental)
# TH -> T (interdental)
# T/D/N/L/S/Z -> S (alveolar)
# SH/CH/J -> C (postalveolar)
# K/G/H/Y/NG -> K (velar/glottal)
# R/W -> W (rounded approximant)
# A/E/I -> A (open/spread vowel)
# O/U -> O (rounded vowel)
def approx_viseme(word):
    w = word.lower()
    # Replace common digraphs first
    for dg, v in [("th", "T"), ("sh", "C"), ("ch", "C"), ("ph", "F"), ("wh", "W"), ("oo", "O"), ("ee", "A"), ("ea", "A"), ("ou", "O"), ("ow", "O")]:
        w = w.replace(dg, v)
    out = []
    mapping = {
        'p':'P','b':'P','m':'P',
        'f':'F','v':'F',
        't':'S','d':'S','n':'S','l':'S','s':'S','z':'S',
        'j':'C','x':'S',
        'k':'K','g':'K','h':'K','q':'K','c':'K',
        'r':'W','w':'W',
        'a':'A','e':'A','i':'A','y':'A',
        'o':'O','u':'O'
    }
    for ch in w:
        v = ch if ch.isupper() else mapping.get(ch, '')
        if v and (not out or out[-1] != v):
            out.append(v)
    return "".join(out)

core_40 = [
    # Pronouns & Core Verbs (10)
    "i", "you", "need", "want", "feel", "call", "help", "stop", "wait", "please",
    # Critical Medical / Needs (14)
    "water", "pain", "nurse", "doctor", "family", "medicine", "breath", "blanket",
    "pillow", "toilet", "food", "sleep", "cough", "suction",
    # States / Modifiers (10)
    "yes", "no", "hot", "cold", "tired", "better", "worse", "more", "less", "now",
    # Body / Comfort (6)
    "head", "chest", "throat", "stomach", "light", "music"
]

ext_60 = [
    # Additional Medical & Comfort (20)
    "oxygen", "mouth", "dry", "itchy", "dizzy", "nausea", "fever", "bleeding",
    "swollen", "tight", "tube", "mask", "bed", "chair", "up", "down",
    "left", "right", "sit", "turn",
    # People & Social (12)
    "mother", "father", "brother", "sister", "wife", "husband", "child", "friend",
    "thank", "sorry", "love", "okay",
    # Questions & Time (14)
    "what", "where", "when", "who", "why", "how", "time", "today",
    "morning", "night", "soon", "later", "again", "done",
    # Actions & Objects (14)
    "open", "close", "wash", "wipe", "drink", "eat", "read", "phone",
    "glasses", "fan", "window", "quiet", "loud", "home"
]

all_100 = core_40 + ext_60
viseme_groups_40 = {}
for w in core_40:
    v = approx_viseme(w)
    viseme_groups_40.setdefault(v, []).append(w)
collisions_40 = {v: ws for v, ws in viseme_groups_40.items() if len(ws) > 1}

viseme_groups_100 = {}
for w in all_100:
    v = approx_viseme(w)
    viseme_groups_100.setdefault(v, []).append(w)
collisions_100 = {v: ws for v, ws in viseme_groups_100.items() if len(ws) > 1}

results["exp6_vocab_viseme_audit"] = {
    "core_40_count": len(core_40),
    "core_40_unique_visemes": len(viseme_groups_40),
    "core_40_collisions": collisions_40,
    "all_100_count": len(all_100),
    "all_100_unique_visemes": len(viseme_groups_100),
    "all_100_collisions": collisions_100
}

print(json.dumps(results, indent=2))
with open("artifacts/file_generation/ttl=63d/intermediate/experiment_results.json", "w") as f:
    json.dump(results, f, indent=2)
