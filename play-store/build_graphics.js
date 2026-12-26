// Composes the store graphics from renders of the real keyboard.
// 1. ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*' --tests '*SettingsTest*'
// 2. node play-store/build_graphics.js        (needs the "playwright" package and Chromium)
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const root = path.join(__dirname, '..');
const shots = path.join(root, 'app/build/screenshots');
const out = path.join(__dirname, 'en-US');
fs.mkdirSync(path.join(out, 'phone'), { recursive: true });

const picture = name => 'data:image/png;base64,' + fs.readFileSync(path.join(shots, name + '.png')).toString('base64');
const icon = (() => {
  const xml = fs.readFileSync(path.join(root, 'app/src/main/res/drawable/ic_launcher_foreground.xml'), 'utf8');
  return [...xml.matchAll(/fillColor="#FF(\w{6})"\s+android:pathData="([^"]+)"/g)].map(m => `<path fill="#${m[1]}" d="${m[2]}"/>`).join('');
})();
const shield = size => `<svg width="${size}" viewBox="28 22 52 64">${icon}</svg>`;

// Renders are 1233 px wide; the first 168 px are transparent headroom for pop-ups (64 dp at 3x, minus the strip).
const HEADROOM = 192 / 1233;
const css = `*{box-sizing:border-box;margin:0}body{font-family:Roboto,'Noto Sans','Noto Naskh Arabic',sans-serif;-webkit-font-smoothing:antialiased}
.page{width:1080px;height:1920px;position:relative;overflow:hidden;color:#fff}
h1{font-size:82px;line-height:1.08;font-weight:700;letter-spacing:-1.5px;position:absolute;left:80px;right:80px;top:96px}
p.sub{position:absolute;left:82px;right:110px;top:296px;font-size:37px;line-height:1.35;opacity:.93}
.phone{position:absolute;left:90px;top:470px;width:900px;height:1600px;border-radius:64px;overflow:hidden;box-shadow:0 40px 90px rgba(0,0,0,.38);border:12px solid #15181c;border-bottom:0;background:#f6f7f9}
.phone.dark{background:#101316}
.kb{position:absolute;left:0;width:876px;overflow:hidden}.kb img{width:876px;display:block}
.bubble{position:absolute;max-width:600px;padding:22px 30px;border-radius:34px;font-size:34px;line-height:1.35;color:#1b1c1f}
.in{left:36px;background:#e4e8ee;border-bottom-left-radius:10px}.out{right:36px;background:#cfe3ff;border-bottom-right-radius:10px}
.dark .in{background:#262b31;color:#eceff3}.dark .out{background:#2b4a80;color:#fff}
.box{position:absolute;left:28px;right:28px;height:92px;border-radius:46px;background:#fff;border:2px solid #d5dae1;font-size:34px;line-height:88px;padding:0 38px;color:#1b1c1f}
.dark .box{background:#1c2126;border-color:#333a42;color:#eceff3}.cursor{display:inline-block;width:4px;height:42px;background:#3b6ee0;vertical-align:-7px;margin-left:3px}
u{text-underline-offset:7px}`;

/** The keyboard ends exactly at the bottom of the page. */
function keyboard(name) {
  const file = path.join(shots, name + '.png');
  const buffer = fs.readFileSync(file);
  const w = buffer.readUInt32BE(16), h = buffer.readUInt32BE(20);
  const height = Math.round(876 * h / w), hidden = Math.round(876 * HEADROOM);
  const bottom = 1920 - 482; // visible height of the phone
  return { html: `<div class="kb" style="top:${bottom - (height - hidden)}px;height:${height - hidden}px"><img src="${picture(name)}" style="margin-top:-${hidden}px"></div>`, top: bottom - (height - hidden) };
}

function chat({ title, sub, colours, name, dark, bubbles, box, rtl }) {
  const k = keyboard(name);
  let y = 70;
  const list = bubbles.map(([side, text, height]) => { const b = `<div class="bubble ${side}" style="top:${y}px"${rtl ? ' dir="rtl"' : ''}>${text}</div>`; y += height || 112; return b; }).join('');
  return `<div class="page" style="background:linear-gradient(150deg,${colours})"><h1>${title}</h1><p class="sub">${sub}</p>
  <div class="phone ${dark ? 'dark' : ''}">${list}<div class="box" style="top:${k.top - 120}px"${rtl ? ' dir="rtl"' : ''}>${box}<span class="cursor"></span></div>${k.html}</div></div>`;
}

const settings = (name, title, sub, colours) => `<div class="page" style="background:linear-gradient(150deg,${colours})"><h1>${title}</h1><p class="sub">${sub}</p><div class="phone"><img src="${picture(name)}" style="width:876px"></div></div>`;

const pages = {
  '1_private': chat({ title: 'Your words stay<br>on your phone', sub: 'No internet permission. No account. No tracking. Open source.', colours: '#0FA38C,#0B4F6C', name: 'store_typing',
    bubbles: [['in', 'Are we still on for the hike?'], ['out', 'Yes! What time?'], ['in', 'The bus leaves at 7'] , ['out', 'Perfect, I will bring breakfast 🥪']], box: 'See you tomorrow <u>morni</u>' }),
  '2_glide': chat({ title: 'Glide from letter<br>to letter', sub: 'Write whole words without lifting your finger.', colours: '#12806f,#0c3f4d', name: 'store_glide',
    bubbles: [['in', 'Any plans for Saturday?'], ['out', 'Not yet, you?'], ['in', 'Beach, if the weather is nice 🌊']], box: 'Have a great <u>weekend</u>' }),
  '3_roman_urdu': chat({ title: 'English and Roman<br>Urdu together', sub: 'Mix languages in one sentence. 29 to choose from.', colours: '#3a56b5,#1a2350', name: 'store_roman', dark: true,
    bubbles: [['in', 'Meeting kab hai?'], ['out', 'Kal subah 10 baje'], ['in', 'Theek hai, shukriya 🙏']], box: 'Aur sab kaisa <u>ha</u>' }),
  '4_urdu': chat({ title: 'Made for Urdu,<br>Hindi, Arabic & more', sub: 'Real suggestions in the script you love.', colours: '#7d46b8,#33185a', name: 'store_urdu', dark: true, rtl: true,
    bubbles: [['in', 'السلام علیکم'], ['out', 'وعلیکم السلام'], ['in', 'کل ملاقات ہوگی؟']], box: 'آپ کیسے ' }),
  '5_emoji': chat({ title: 'Emoji for<br>every mood', sub: 'Over 1,900 emoji with search, skin tones and suggestions.', colours: '#c94a86,#5e1c4b', name: 'store_emoji',
    bubbles: [['in', 'I passed the exam!!'], ['out', 'No way! Congratulations 🎉🥳'], ['in', 'Thank you 🥰']], box: 'So proud of you ' }),
  '6_themes': settings('settings_theme', 'Make it yours', 'Colours, key borders, your own photo, one-handed and floating modes.', '#d9822b,#7a3210'),
};

(async () => {
  const browser = await chromium.launch();
  const shoot = async (html, width, height, file) => {
    const page = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1 });
    await page.setContent(`<style>${css}</style>${html}`);
    await page.screenshot({ path: file });
    await page.close();
  };
  for (const [name, html] of Object.entries(pages)) await shoot(html, 1080, 1920, path.join(out, 'phone', name + '.png'));
  const gradient = 'linear-gradient(135deg,#0FA38C,#0B4F6C)';
  await shoot(`<svg width="512" height="512" viewBox="14 14 80 80" style="background:${gradient};display:block">${icon}</svg>`, 512, 512, path.join(out, 'icon.png'));
  await shoot(`<div style="width:1024px;height:500px;position:relative;overflow:hidden;background:${gradient};color:#fff">
    <div style="position:absolute;left:64px;top:92px">${shield(92)}</div>
    <div style="position:absolute;left:62px;top:222px;font-size:66px;font-weight:700;letter-spacing:-1px">SafeBoard</div>
    <div style="position:absolute;left:66px;top:310px;font-size:27px;line-height:1.4;width:400px;opacity:.95">The smart keyboard that keeps your words on your phone</div>
    <div style="position:absolute;left:500px;top:140px;width:640px;border-radius:30px 0 0 0;overflow:hidden;box-shadow:0 24px 60px rgba(0,0,0,.35)"><img src="${picture('store_glide_base')}" style="width:640px;display:block;margin-top:-${Math.round(640 * HEADROOM)}px"></div>
  </div>`, 1024, 500, path.join(out, 'feature_graphic.png'));
  await browser.close();
})();
