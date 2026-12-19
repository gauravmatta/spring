// Scene timing, mirrored from ai-service/video.py so the form can warn before a render is started.

// Each Wan clip is CLIP_FRAMES (81) frames at 24 fps, and joined clips share one frame: 80 / 24 s per clip.
// Update this together with CLIP_FRAMES / VIDEO_FPS in ai-service/video.py.
export const CLIP_SECONDS = 80 / 24;

// Pauses the AI service puts between sentences and after each line (SENTENCE_GAP, LINE_GAP)
const SENTENCE_GAP = 0.2;
const LINE_GAP = 0.6;

// Bark's pace varies a lot between voices and takes. Measured on two renders of this app: 21 words took ~9 s
// (0.39 s per word, speaker 0) and 20 words took ~13.4 s (0.64 s per word, speaker 9). Only the voicing step knows
// the real length, so this is a wide range and the warning errs towards "might not fit".
const SECONDS_PER_WORD = { fast: 0.38, slow: 0.65 };

/** Rounds like Python's round(): halves go to the even number (4.5 -> 4), as clips_for() does. */
function roundHalfEven(x) {
  const r = Math.round(x);
  return Math.abs(x % 1) === 0.5 && r % 2 !== 0 ? r - 1 : r;
}

export function clipsFor(durationSeconds) {
  return Math.max(1, roundHalfEven(durationSeconds / CLIP_SECONDS));
}

/** The length of the rendered video, which is a whole number of clips and so rarely the chosen length exactly. */
export function videoSeconds(durationSeconds) {
  return clipsFor(durationSeconds) * CLIP_SECONDS;
}

// Bark cues such as [laughs] take about as long as a word, so count them as one
const WORD = /\[[^\]]*\]|[\p{L}\p{N}']+/gu;
const sentences = (text) => text.trim().split(/(?<=[.!?…])\s+/).filter(Boolean).length || 1;

/** Estimated speaking time of the dialogue as { low, high } seconds, including the pauses the service adds. */
export function speechSeconds(lines) {
  let words = 0;
  let pauses = 0;
  for (const l of lines) {
    words += (l.text.match(WORD) ?? []).length;
    pauses += sentences(l.text) * SENTENCE_GAP + LINE_GAP;
  }
  return { low: words * SECONDS_PER_WORD.fast + pauses, high: words * SECONDS_PER_WORD.slow + pauses };
}

/** The shortest length on the scene slider whose video is at least `seconds` long, or null if none is. */
export function lengthThatFits(seconds, { step, max }) {
  for (let d = step; d <= max; d += step) {
    if (videoSeconds(d) >= seconds) return d;
  }
  return null;
}
