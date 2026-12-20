#![cfg_attr(any(target_os = "none", wp2_sim), no_main, cfg_attr(target_os = "none", no_std))]

#[cfg(not(any(target_os = "none", wp2_sim)))]
fn main() {}

#[cfg(any(target_os = "none", wp2_sim))]
mod device {
    use cmf_wp2_app::{Api, BUTTON, PAUSE, RESUME, TOUCH_DOWN};

    cmf_wp2_app::entry!(main);

    fn draw(api: &Api, page: u8) {
        api.rect(0, 0, api.width, api.height, 0x0000);
        api.text(105, 76, "CMF AI", 0x07FF);
        api.text(89, 116, "Assistant", 0xFFFF);
        api.text(73, 180, "Tap to start", 0xFFFF);
        api.text(73, 212, "Voice / Chat", 0x8410);
        api.text(65, 300, "Phone link: later", 0x8410);
        if page == 1 {
            api.rect(65, 340, 336, 42, 0x2124);
            api.text(89, 352, "Waiting for phone", 0xFFFF);
        } else {
            api.rect(65, 340, 336, 42, 0x2124);
            api.text(105, 352, "Ready to connect", 0xFFFF);
        }
        api.show();
    }

    pub fn main(api: &'static Api) -> i32 {
        let mut page = 0u8;
        draw(api, page);
        loop {
            let Some(event) = api.event(u32::MAX) else { continue };
            match event.kind {
                BUTTON => return 0,
                TOUCH_DOWN => {
                    page ^= 1;
                    draw(api, page);
                }
                PAUSE => loop {
                    match api.event(u32::MAX).map(|e| e.kind) {
                        Some(RESUME) => { draw(api, page); break; }
                        Some(BUTTON) => return 0,
                        _ => {}
                    }
                },
                _ => {}
            }
        }
    }
}
