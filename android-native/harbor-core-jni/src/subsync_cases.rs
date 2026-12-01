use super::solve;

type Span = (f32, f32);

fn random(seed: &mut u32) -> f32 {
    *seed = seed.wrapping_mul(1664525).wrapping_add(1013904223);
    (*seed >> 8) as f32 / (1u32 << 24) as f32
}

fn dialogue(seed: u32, duration: f32) -> Vec<Span> {
    let (mut seed, mut t) = (seed, 2.0);
    let mut lines = Vec::new();
    while t < duration {
        let d = 0.45 + random(&mut seed) * 2.6;
        lines.push((t, t + d));
        t += d + 0.2 + random(&mut seed) * 6.0;
    }
    lines
}

fn observed(cues: &[Span], windows: &[Span], ratio: f32, offset: f32) -> Vec<Span> {
    windows
        .iter()
        .flat_map(|&(start, end)| {
            cues.iter().filter_map(move |&(a, b)| {
                let a = (a * ratio + offset).max(start);
                let b = (b * ratio + offset).min(end);
                (b > a).then_some((a, b))
            })
        })
        .collect()
}

#[test]
fn synthetic_match_report() {
    let total = 1800.0;
    let cues = dialogue(19, total);
    let windows = [
        (90.0, 121.0),
        (590.0, 624.0),
        (1010.0, 1033.0),
        (1700.0, 1734.0),
    ];
    let offset = -8.37;
    let pal_to_ntsc = 30.0 / 25.0;
    let film_to_pal = 25.0 * 1001.0 / 24000.0;
    let mut partial = cues.clone();
    partial = partial
        .into_iter()
        .enumerate()
        .filter_map(|(i, line)| (i % 4 != 0).then_some(line))
        .collect();
    partial.extend(
        cues.iter()
            .step_by(7)
            .map(|&(_, end)| (end + 0.2, end + 0.8)),
    );

    let shifted = observed(&cues, &windows, 1.0, offset);
    let speech_in_two = observed(&cues, &windows[1..3], 1.0, offset);
    let mut noisy = shifted.clone();
    noisy.retain(|&(a, _)| a < windows[3].0);
    noisy.extend(observed(&dialogue(65, total), &windows[3..], 1.0, 0.0));
    let wrong = observed(&dialogue(810, total), &windows, 1.0, 0.0);
    let mut inconsistent = observed(&cues, &windows[..1], 1.0, offset);
    for (window, shift) in windows[1..].iter().zip([17.0, -35.0, 48.0]) {
        inconsistent.extend(observed(&cues, &[*window], 1.0, shift));
    }

    let cases = [
        ("shifted", shifted.clone(), &cues, Some((offset, 1.0))),
        (
            "film/PAL",
            observed(&cues, &windows, film_to_pal, 7.02),
            &cues,
            Some((7.02, film_to_pal)),
        ),
        (
            "PAL/30",
            observed(&cues, &windows, pal_to_ntsc, -3.21),
            &cues,
            Some((-3.21, pal_to_ntsc)),
        ),
        ("partial cues", shifted, &partial, Some((offset, 1.0))),
        (
            "two silent windows",
            speech_in_two,
            &cues,
            Some((offset, 1.0)),
        ),
        ("noisy window", noisy, &cues, Some((offset, 1.0))),
        ("wrong subtitle", wrong, &cues, None),
        ("inconsistent edits", inconsistent, &cues, None),
    ];
    let mut correct = 0;
    for (name, speech, cues, expected) in cases {
        let actual = solve(&speech, &windows, cues, total);
        let ok = match (actual.as_ref(), expected) {
            (Some(result), Some((offset, ratio))) => {
                assert!(result.confidence.is_finite() && (0.0..=1.0).contains(&result.confidence));
                (result.offset_sec - offset).abs() <= 0.15
                    && (result.ratio - ratio).abs() <= 0.000_01
            }
            (None, None) => true,
            _ => false,
        };
        correct += usize::from(ok);
        eprintln!(
            "{name}: {actual:?} ({})",
            if ok { "correct" } else { "incorrect" }
        );
    }
    assert_eq!(correct, 8);
}

#[test]
fn dominant_window_does_not_overrule_three_different_edits() {
    let total = 1800.0;
    let cues = dialogue(19, total);
    let windows = [
        (90.0, 210.0),
        (590.0, 602.0),
        (1010.0, 1022.0),
        (1700.0, 1712.0),
    ];
    let mut speech = Vec::new();
    for (window, shift) in windows.iter().zip([-8.37, 17.0, -35.0, 48.0]) {
        speech.extend(observed(&cues, &[*window], 1.0, shift));
    }
    let actual = solve(&speech, &windows, &cues, total);
    assert!(
        actual.is_none(),
        "accepted a transform contradicted by three windows: {actual:?}"
    );
}

#[test]
fn recovers_a_large_negative_shift_near_the_end() {
    let total = 1200.0;
    let cues = dialogue(723, total + 60.0);
    let windows = [(20.0, 50.0), (1160.0, total)];
    let speech = observed(&cues, &windows, 1.0, -59.42);
    let actual = solve(&speech, &windows, &cues, total).expect("late cues should be searchable");
    assert!((actual.offset_sec + 59.42).abs() < 0.03, "{actual:?}");
    assert_eq!(actual.ratio, 1.0);
}

#[test]
fn accepts_distinct_delay_in_a_single_excerpt() {
    let cues = vec![
        (4.0, 5.2),
        (8.5, 10.3),
        (14.2, 15.8),
        (21.6, 23.0),
        (27.1, 28.5),
        (32.6, 34.1),
        (40.2, 41.4),
        (45.9, 47.3),
    ];
    let windows = [(0.0, 60.0)];
    let speech = observed(&cues, &windows, 1.0, 3.2);
    let actual =
        solve(&speech, &windows, &cues, 60.0).expect("distinct dialogue should establish delay");
    assert!((actual.offset_sec - 3.2).abs() < 0.03, "{actual:?}");
    assert_eq!(actual.ratio, 1.0);
}

#[test]
fn rejects_equally_plausible_lags() {
    let excerpt = [
        (2.0, 3.1),
        (5.6, 7.2),
        (10.3, 11.4),
        (14.7, 16.9),
        (20.8, 22.3),
        (26.1, 28.4),
    ];
    let windows = [(40.0, 70.0), (440.0, 470.0)];
    let mut cues = Vec::new();
    for start in [0.0, 40.0, 400.0, 440.0] {
        cues.extend(excerpt.iter().map(|&(a, b)| (a + start, b + start)));
    }
    let speech = observed(&cues, &windows, 1.0, 0.0);
    assert!(solve(&speech, &windows, &cues, 500.0).is_none());
}

#[test]
fn adjacent_windows_can_independently_support_drift() {
    let cues = dialogue(895, 420.0);
    let windows = [(200.0, 245.0), (245.0, 295.0)];
    let speech = observed(&cues, &windows, 25.0 / 30.0, 5.17);
    let actual =
        solve(&speech, &windows, &cues, 420.0).expect("adjacent windows have distinct audio");
    assert!((actual.offset_sec - 5.17).abs() < 0.03, "{actual:?}");
    assert!((actual.ratio - 25.0 / 30.0).abs() < 0.000_01, "{actual:?}");
}
