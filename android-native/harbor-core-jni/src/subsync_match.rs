const GRID_HZ: i64 = 100;
const MAX_LAG: i64 = 60 * GRID_HZ;
const PEAK_GUARD: usize = GRID_HZ as usize;
const WINDOW_AGREEMENT: usize = PEAK_GUARD / 2;
const MIN_WINDOW: i64 = 8 * GRID_HZ;
const RATES: [f64; 4] = [24_000.0 / 1_001.0, 24.0, 25.0, 30.0];

type Span = (i64, i64);

#[derive(Debug)]
pub(super) struct SyncResult {
    pub offset_sec: f32,
    pub ratio: f32,
    pub confidence: f32,
}

fn grid(seconds: f64) -> i64 {
    (seconds * GRID_HZ as f64).round() as i64
}

fn union(intervals: &[(f32, f32)], ratio: f64, limit: i64, merge_adjacent: bool) -> Vec<Span> {
    let mut spans: Vec<_> = intervals
        .iter()
        .filter(|(a, b)| a.is_finite() && b.is_finite())
        .filter_map(|&(a, b)| {
            let a = grid(f64::from(a) * ratio).clamp(0, limit);
            let b = grid(f64::from(b) * ratio).clamp(0, limit);
            (a < b).then_some((a, b))
        })
        .collect();
    spans.sort_unstable();
    let mut merged: Vec<Span> = Vec::new();
    for (a, b) in spans {
        if let Some(last) = merged
            .last_mut()
            .filter(|last| a < last.1 || (merge_adjacent && a == last.1))
        {
            last.1 = last.1.max(b);
        } else {
            merged.push((a, b));
        }
    }
    merged
}

fn intersecting(spans: &[Span], (start, end): Span) -> &[Span] {
    let first = spans.partition_point(|&(_, b)| b <= start);
    let last = spans.partition_point(|&(a, _)| a < end);
    &spans[first..last]
}

struct Window {
    span: Span,
    speech: Vec<Span>,
    spoken: i64,
}

impl Window {
    fn new(span: Span, speech: &[Span]) -> Option<Self> {
        let (start, end) = span;
        let length = end - start;
        if length < MIN_WINDOW {
            return None;
        }
        let speech: Vec<_> = intersecting(speech, span)
            .iter()
            .map(|&(a, b)| (a.max(start), b.min(end)))
            .collect();
        let spoken: i64 = speech.iter().map(|&(a, b)| b - a).sum();
        // Silence and nearly continuous speech offer no useful timing evidence.
        (speech.len() >= 2 && spoken >= GRID_HZ && spoken as f64 <= 0.85 * length as f64).then_some(
            Self {
                span,
                speech,
                spoken,
            },
        )
    }

    fn length(&self) -> i64 {
        self.span.1 - self.span.0
    }
}

// The overlap of two intervals as one slides past the other is a trapezoid.
// Add its four changes in slope, then integrate to obtain the same overlap as
// correlating binary masks at 100 Hz. No buffer spans the full media timeline.
struct OverlapCurve {
    slope_changes: Vec<i32>,
    overlap: i64,
    slope: i64,
}

impl OverlapCurve {
    fn new() -> Self {
        Self {
            slope_changes: vec![0; (2 * MAX_LAG + 1) as usize],
            overlap: 0,
            slope: 0,
        }
    }

    fn add_intersections(&mut self, (a, b): Span, cues: &[Span]) {
        for &(c, d) in intersecting(cues, (a - MAX_LAG, b + MAX_LAG)) {
            for (lag, delta) in [(a - d, 1), (a - c, -1), (b - d, -1), (b - c, 1)] {
                let index = lag + MAX_LAG;
                if index < 0 {
                    self.overlap -= index * i64::from(delta);
                    self.slope += i64::from(delta);
                } else if index <= 2 * MAX_LAG {
                    self.slope_changes[index as usize] += delta;
                }
            }
        }
    }

    fn overlaps(self) -> impl Iterator<Item = i64> {
        let (mut overlap, mut slope) = (self.overlap, self.slope);
        self.slope_changes.into_iter().map(move |change| {
            let current = overlap;
            slope += i64::from(change);
            overlap += slope;
            current
        })
    }
}

#[derive(Clone, Copy)]
struct Score {
    ncc: f32,
    coverage: f32,
}

fn correlate(window: &Window, cues: &[Span]) -> Vec<Score> {
    let mut cue_time = OverlapCurve::new();
    cue_time.add_intersections(window.span, cues);
    let mut matched_time = OverlapCurve::new();
    for &speech in &window.speech {
        matched_time.add_intersections(speech, cues);
    }
    let n = window.length() as f64;
    let x = window.spoken as f64;
    let var_x = x * (1.0 - x / n);
    cue_time
        .overlaps()
        .zip(matched_time.overlaps())
        .map(|(y, xy)| {
            if y < GRID_HZ || y == window.length() {
                return Score {
                    ncc: 0.0,
                    coverage: 0.0,
                };
            }
            let (y, xy) = (y as f64, xy as f64);
            let var_y = y * (1.0 - y / n);
            Score {
                ncc: ((xy - x * y / n) / (var_x * var_y).sqrt()) as f32,
                coverage: (xy / x.max(y)) as f32,
            }
        })
        .collect()
}

fn peak_index(values: impl Iterator<Item = f32>) -> usize {
    values
        .enumerate()
        .max_by(|a, b| a.1.total_cmp(&b.1))
        .map_or(0, |(i, _)| i)
}

struct Candidate {
    ratio: f64,
    lag: i64,
    ncc: f32,
    reliable: bool,
}

fn candidate(ratio: f64, cues: &[Span], windows: &[Window]) -> Candidate {
    let curves: Vec<_> = windows
        .iter()
        .map(|window| correlate(window, cues))
        .collect();
    let mut combined = vec![0.0; (2 * MAX_LAG + 1) as usize];
    let mut total_weight = 0.0;
    for (window, curve) in windows.iter().zip(&curves) {
        let weight = window.length().min(30 * GRID_HZ) as f32;
        total_weight += weight;
        for (combined, local) in combined.iter_mut().zip(curve) {
            *combined += weight * local.ncc;
        }
    }
    for ncc in &mut combined {
        *ncc /= total_weight;
    }
    let index = peak_index(combined.iter().copied());
    let lag = index as i64 - MAX_LAG;
    let ncc = combined[index];
    let mean = combined.iter().sum::<f32>() / combined.len() as f32;
    let variance = combined.iter().map(|v| (v - mean).powi(2)).sum::<f32>() / combined.len() as f32;
    let z = (ncc - mean) / variance.sqrt().max(1e-6);
    let second = combined
        .iter()
        .enumerate()
        .filter(|(i, _)| index.abs_diff(*i) > PEAK_GUARD)
        .map(|(_, &value)| value)
        .fold(0.0, f32::max);

    let mut agreeing = 0;
    let mut first = 0;
    let mut last = 0;
    for (window, curve) in windows.iter().zip(&curves) {
        let local = peak_index(curve.iter().map(|score| score.ncc));
        let score = curve[index];
        if local.abs_diff(index) > WINDOW_AGREEMENT || score.ncc < 0.30 || score.coverage < 0.35 {
            continue;
        }
        let center = window.span.0 + window.length() / 2;
        if agreeing == 0 {
            first = center;
        }
        last = center;
        agreeing += 1;
    }

    let reliable = if windows.len() == 1 {
        // A long, distinct excerpt can establish a delay on its own.
        windows[0].length() >= 30 * GRID_HZ
            && windows[0].speech.len() >= 6
            && ratio == 1.0
            && agreeing == 1
            && ncc >= 0.65
            && ncc >= 1.5 * second
    } else {
        let drift_is_observable =
            ratio == 1.0 || (ratio - 1.0).abs() * (last - first) as f64 >= 35.0;
        agreeing > windows.len() / 2 && drift_is_observable && ncc >= 0.35 && ncc >= 1.2 * second
    };
    Candidate {
        ratio,
        lag,
        ncc,
        reliable: reliable && z >= 4.5 && lag.abs() < MAX_LAG,
    }
}

impl Candidate {
    fn differs_from(&self, other: &Self, at: i64) -> bool {
        // Compare offsets at the same cue time, obtained by undoing this transform.
        let cue_time = (at - self.lag) as f64 / self.ratio;
        let difference = (other.ratio - self.ratio) * cue_time + (other.lag - self.lag) as f64;
        difference.abs() > 0.75 * GRID_HZ as f64
    }
}

/// In film seconds, `t` shows cue time `(t - offset_sec) / ratio`.
pub(super) fn solve(
    speech: &[(f32, f32)],
    windows: &[(f32, f32)],
    cues: &[(f32, f32)],
    total_sec: f32,
) -> Option<SyncResult> {
    let length = grid(f64::from(total_sec));
    if !total_sec.is_finite() || !(20 * GRID_HZ..=i64::MAX / 4).contains(&length) || cues.len() < 4
    {
        return None;
    }
    let speech = union(speech, 1.0, length, true);
    // Adjacent windows contain distinct audio, while overlapping windows can vote only once.
    let windows: Vec<_> = union(windows, 1.0, length, false)
        .into_iter()
        .filter_map(|span| Window::new(span, &speech))
        .collect();
    if windows.iter().map(Window::length).sum::<i64>() < 20 * GRID_HZ
        || windows.iter().map(|w| w.spoken).sum::<i64>() < 4 * GRID_HZ
        || windows.iter().map(|w| w.speech.len()).sum::<usize>() < 5
    {
        return None;
    }

    let ratios = std::iter::once(1.0).chain(RATES.iter().flat_map(|&source| {
        RATES
            .iter()
            .filter(move |&&target| source != target)
            .map(move |&target| target / source)
    }));
    let candidates: Vec<_> = ratios
        .filter(|&ratio| ratio == 1.0 || windows.len() > 1)
        .map(|ratio| candidate(ratio, &union(cues, ratio, length + MAX_LAG, true), &windows))
        .collect();
    let best = candidates
        .iter()
        .filter(|m| m.reliable)
        .max_by(|a, b| a.ncc.total_cmp(&b.ncc))?;
    let first = windows.first()?.span.0;
    let last = windows.last()?.span.1;
    if candidates.iter().any(|other| {
        other.ncc * 1.12 > best.ncc
            && (best.differs_from(other, first) || best.differs_from(other, last))
    }) {
        return None;
    }
    Some(SyncResult {
        offset_sec: best.lag as f32 / GRID_HZ as f32,
        ratio: best.ratio as f32,
        confidence: best.ncc.clamp(0.0, 1.0),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn overlap_curve_equals_shifted_binary_intersections() {
        let speech = [(2300, 2600), (9980, 10150), (12500, 12800)];
        let cues = [(1030, 1300), (7000, 9000), (10150, 10265), (17980, 18050)];
        let mut curve = OverlapCurve::new();
        for &span in &speech {
            curve.add_intersections(span, &cues);
        }
        for (lag, actual) in (-MAX_LAG..=MAX_LAG).zip(curve.overlaps()) {
            let mut expected = 0;
            for (a, b) in speech {
                for (c, d) in cues {
                    expected += (b.min(d + lag) - a.max(c + lag)).max(0);
                }
            }
            assert_eq!(actual, expected, "lag {lag}");
        }
    }
}
