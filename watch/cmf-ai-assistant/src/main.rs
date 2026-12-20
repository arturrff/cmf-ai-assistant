#![no_std]
#![no_main]

use cmf_wp2_app::{Api, BUTTON, MESSAGE, PAUSE, RESUME, TOUCH_DOWN};
use cmf_wp2_app::adpcm::{self, State};
use cmf_wp2_app::mic::Voice;

cmf_wp2_app::entry!(main);

// 224 samples -> 115-byte ADPCM block; 3-byte header keeps every BLE message <= 128 B.
const BLOCK_SAMPLES: usize = 224;
static mut SAMPLES: [i16; BLOCK_SAMPLES] = [0; BLOCK_SAMPLES];
static mut INBOX: [u8; 128] = [0; 128];

fn draw(api: &Api, mode: u8, line: &str) {
    api.rect(0, 0, api.width, api.height, 0x0841);
    api.text(112, 68, "CMF AI", 0x07FF);
    match mode {
        1 => {
            api.text(80, 132, "Listening...", 0xFFFF);
            api.text(72, 180, "Tap to finish", 0xBDF7);
            api.text(88, 218, "Voice sent to phone", 0x8410);
        }
        2 => {
            api.text(88, 132, "Thinking...", 0xFFFF);
            api.text(64, 180, "Waiting for answer", 0xBDF7);
        }
        3 => {
            api.text(72, 126, "Phone answer:", 0x07FF);
            api.text(40, 166, line, 0xFFFF);
            api.text(64, 350, "Tap to record again", 0xBDF7);
        }
        _ => {
            api.text(80, 132, "Tap to speak", 0xFFFF);
            api.text(64, 180, "Use watch microphone", 0xBDF7);
            api.text(72, 350, "Phone must be connected", 0x8410);
        }
    }
    api.show();
}

fn send_audio_block(api: &Api, state: &mut State, count: usize) {
    if count == 0 { return; }
    let samples = unsafe { &mut *core::ptr::addr_of_mut!(SAMPLES) };
    let actual = count.min(BLOCK_SAMPLES);
    let padded = if actual % 2 == 0 { actual } else {
        samples[actual] = 0;
        actual + 1
    };
    let mut packet = [0u8; 128];
    packet[0] = b'V';
    packet[1] = b'1';
    packet[2] = actual as u8;
    let written = adpcm::encode_block(state, &samples[..padded], &mut packet[3..]);
    if written > 0 {
        let _ = api.send(&packet[..3 + written]);
    }
}

fn send_text(api: &Api, tag: &[u8; 2]) {
    let _ = api.send(tag);
}

fn main(api: &'static Api) -> i32 {
    let mut mode = 0u8; // 0 ready, 1 recording, 2 waiting, 3 answer
    let mut answer = [0u8; 64];
    let mut answer_len = 0usize;
    let mut voice: Option<Voice> = None;
    let mut adpcm = State::default();
    let mut sample_count = 0usize;
    draw(api, mode, "");

    loop {
        if mode == 1 {
            if let Some(v) = voice.as_mut() {
                let samples = unsafe { &mut *core::ptr::addr_of_mut!(SAMPLES) };
                let mut filled = sample_count;
                let _ = v.pump(api, |sample| {
                    if filled < BLOCK_SAMPLES {
                        samples[filled] = sample;
                        filled += 1;
                    }
                });
                sample_count = filled;
                if sample_count == BLOCK_SAMPLES {
                    send_audio_block(api, &mut adpcm, sample_count);
                    sample_count = 0;
                }
            }
        }

        if let Some(event) = api.event(20) {
            match event.kind {
                BUTTON => {
                    if mode == 1 {
                        if let Some(v) = voice.take() {
                            Voice::stop(api);
                            let _ = v;
                        }
                        send_audio_block(api, &mut adpcm, sample_count);
                        sample_count = 0;
                        send_text(api, b"E1");
                        mode = 2;
                        draw(api, mode, "");
                    } else {
                        return 0;
                    }
                }
                TOUCH_DOWN => {
                    if mode == 0 || mode == 3 {
                        let (v, rc) = Voice::start(api);
                        if rc == 0 {
                            voice = Some(v);
                            adpcm = State::default();
                            sample_count = 0;
                            send_text(api, b"A1");
                            mode = 1;
                            draw(api, mode, "");
                        } else {
                            mode = 0;
                            draw(api, mode, "Mic unavailable");
                        }
                    } else if mode == 1 {
                        if let Some(v) = voice.take() {
                            Voice::stop(api);
                            let _ = v;
                        }
                        send_audio_block(api, &mut adpcm, sample_count);
                        sample_count = 0;
                        send_text(api, b"E1");
                        mode = 2;
                        draw(api, mode, "");
                    }
                }
                MESSAGE => {
                    let inbox = unsafe { &mut *core::ptr::addr_of_mut!(INBOX) };
                    if let Some(msg) = api.recv(inbox) {
                        if msg.len() >= 2 && msg[0] == b'R' && msg[1] == b'1' {
                            answer_len = (msg.len() - 2).min(answer.len());
                            answer[..answer_len].copy_from_slice(&msg[2..2 + answer_len]);
                            let text = core::str::from_utf8(&answer[..answer_len]).unwrap_or("Answer received");
                            mode = 3;
                            draw(api, mode, text);
                        } else if msg.len() >= 2 && msg[0] == b'X' && msg[1] == b'1' {
                            mode = 0;
                            draw(api, mode, "Phone connection needed");
                        }
                    }
                }
                PAUSE => {
                    if mode == 1 {
                        Voice::stop(api);
                        voice = None;
                        send_audio_block(api, &mut adpcm, sample_count);
                        sample_count = 0;
                        send_text(api, b"E1");
                        mode = 2;
                    }
                    loop {
                        match api.event(u32::MAX).map(|e| e.kind) {
                            Some(RESUME) => { draw(api, mode, ""); break; }
                            Some(BUTTON) => return 0,
                            _ => {}
                        }
                    }
                }
                _ => {}
            }
        }

        if mode == 2 {
            let inbox = unsafe { &mut *core::ptr::addr_of_mut!(INBOX) };
            if let Some(msg) = api.recv(inbox) {
                if msg.len() >= 2 && msg[0] == b'R' && msg[1] == b'1' {
                    answer_len = (msg.len() - 2).min(answer.len());
                    answer[..answer_len].copy_from_slice(&msg[2..2 + answer_len]);
                    let text = core::str::from_utf8(&answer[..answer_len]).unwrap_or("Answer received");
                    mode = 3;
                    draw(api, mode, text);
                }
            }
        }
    }
}
