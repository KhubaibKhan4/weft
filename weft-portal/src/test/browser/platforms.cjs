// Records one sale on Android, iPhone, desktop and web at the same time, for the Platforms page. Needs ffmpeg and a Mac.
//
// 1. Run `./gradlew :sample-server:installDist` and start sample-server/build/install/sample-server/bin/sample-server.
// 2. Run `./gradlew :sample:wasmJsBrowserDistribution`, and serve sample/build/dist/wasmJs/productionExecutable on port 8098.
// 3. Open the sample on an Android emulator and in an iPhone simulator. Put their Dashboard screens in RAW as <android|ios>-charts.png and
//    <android|ios>-charts-dark.png. Then choose "Server" and "Shop" on both.
// 4. Run this with ADB=<path to adb> and DESKTOP=<command that starts sample.DesktopPictures; it gets a folder for its frames>.
//
// KEEP=yes uses the recordings of the last time again.
const { chromium } = require("playwright-core"), fs = require("node:fs"), path = require("node:path"), { execFileSync, spawn } = require("node:child_process");
const RAW = path.resolve(process.env.RAW || "platform-frames"), OUT = path.resolve(__dirname, "../../main/resources/weft-portal/pictures"), ADB = process.env.ADB || "adb", STEP = 80, LENGTH = 75, BEFORE = 19, AFTER = 56, HOLD = "tpad=stop_mode=clone:stop_duration=3,";
const wait = (ms) => new Promise((f) => setTimeout(f, ms)), ended = (p) => new Promise((f) => p.on("exit", f)), ffmpeg = (...args) => execFileSync("ffmpeg", ["-y", "-loglevel", "error", ...args], { maxBuffer: 1 << 28 });
const fresh = (name) => { const dir = path.join(RAW, name); fs.rmSync(dir, { recursive: true, force: true }); fs.mkdirSync(dir, { recursive: true }); return dir; };

async function record(browser) {
  const web = fresh("web"), page = await browser.newPage({ viewport: { width: 920, height: 560 }, deviceScaleFactor: 1.5 });
  const click = async (x, y) => { await page.mouse.click(x, y); await page.mouse.move(400, 2); await wait(2500); };
  await page.goto("http://localhost:8098/"); await wait(5000); await click(775, 28); await click(150, 364);
  const android = spawn(ADB, ["shell", "screenrecord", "--bit-rate", "12000000", "--time-limit", "60", "/sdcard/weft.mp4"]), ios = spawn("xcrun", ["simctl", "io", "booted", "recordVideo", "--codec", "h264", "--force", path.join(RAW, "ios.mp4")]);
  const over = Promise.all([ended(ios), ended(android)]);
  await wait(2000); let done = false; const desktop = spawn("sh", ["-c", `${process.env.DESKTOP} "${fresh("desktop")}"`], { stdio: ["ignore", "ignore", "inherit"] }); desktop.on("exit", () => { done = true; });
  while (!done) { const at = Date.now(); fs.writeFileSync(path.join(web, at + ".png"), await page.screenshot()); await wait(Math.max(0, STEP - (Date.now() - at))); }
  ios.kill("SIGINT"); try { execFileSync(ADB, ["shell", "pkill", "-INT", "screenrecord"]); } catch { /* it had ended */ } await over; execFileSync(ADB, ["pull", "/sdcard/weft.mp4", path.join(RAW, "android.mp4")]);
  await click(28, 82); await click(762, 360); await page.screenshot({ path: path.join(RAW, "web-charts.png") }); await page.close();
}

/** The frames in which the sale begins and ends, found in small gray pictures. */
function changes(args) {
  const size = 40 * 60, gray = ffmpeg(...args, "-vf", `${HOLD}fps=${1000 / STEP},scale=40:60,format=gray`, "-f", "rawvideo", "-"), count = gray.length / size;
  const next = (like, from) => { for (let f = from; f < count; f++) { let sum = 0; for (let i = 0; i < size; i++) sum += Math.abs(gray[f * size + i] - gray[like * size + i]); if (sum / size > 1.2) return f; } throw new Error("Nothing changed in " + args); };
  const on = next(0, 1); return [on, next(on + 12, on + 12)];
}
/** The films are as long as the one of the desktop app. Where another one waited longer with the sale, that wait is shorter. */
const moment = ([on, off], i) => i < AFTER ? Math.min(on - BEFORE + i, off - 1) : off + i - AFTER;
/** Makes the GIF from the frames that [frame] names, and returns one with the sale. */
function film(name, frame, width) {
  const dir = fresh("cut-" + name); for (let i = 0; i < LENGTH; i++) fs.copyFileSync(frame(i), path.join(dir, String(i).padStart(3, "0") + ".png"));
  ffmpeg("-framerate", "12.5", "-i", path.join(dir, "%03d.png"), "-filter_complex", `[0]scale=${width}:-2:flags=lanczos,split[a][b];[a]palettegen=max_colors=128:stats_mode=full[p];[b][p]paletteuse=dither=none:diff_mode=rectangle`, "-loop", "0", `${OUT}/p-${name}.gif`); return path.join(dir, "045.png");
}

(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true }), draw = await browser.newPage(), data = (file) => "data:image/png;base64," + fs.readFileSync(file, "base64");
  const webp = async (png, name, width) => { const url = await draw.evaluate(async ([png, width]) => { const i = new Image(); i.src = png; await i.decode(); const c = document.createElement("canvas"); c.width = width; c.height = Math.round(i.height * width / i.width); const g = c.getContext("2d"); g.imageSmoothingQuality = "high"; g.drawImage(i, 0, 0, c.width, c.height); return c.toDataURL("image/webp", .88); }, [png, width]); fs.writeFileSync(`${OUT}/p-${name}.webp`, Buffer.from(url.split(",")[1], "base64")); };
  if (!process.env.KEEP) await record(browser);
  const sale = { desktop: film("desktop", (i) => path.join(RAW, "desktop", `f${String(i).padStart(3, "0")}.png`), 760) };
  for (const name of ["android", "ios"]) {
    const video = path.join(RAW, name + ".mp4"), at = changes(["-i", video]), dir = fresh("all-" + name); ffmpeg("-i", video, "-vf", `${HOLD}fps=${1000 / STEP}`, path.join(dir, "%05d.png"));
    const all = fs.readdirSync(dir).sort(); sale[name] = film(name, (i) => path.join(dir, all[Math.min(all.length - 1, Math.max(0, moment(at, i)))]), 300);
  }
  {
    // The pictures of the web page were not taken at even times.
    const dir = path.join(RAW, "web"), all = fs.readdirSync(dir).sort(), time = (f) => parseInt(f), list = path.join(RAW, "web.txt"); fs.writeFileSync(list, all.map((f, i) => `file '${path.join(dir, f)}'\nduration ${(all[i + 1] ? time(all[i + 1]) - time(f) : STEP) / 1000}`).join("\n"));
    const at = changes(["-f", "concat", "-safe", "0", "-i", list]), start = time(all[0]); sale.web = film("web", (i) => path.join(dir, all.findLast((f) => time(f) <= start + moment(at, i) * STEP) ?? all[0]), 760);
  }
  for (const [name, file] of Object.entries(sale)) await webp(data(file), name, name === "android" || name === "ios" ? 480 : 1200);

  // One picture for each platform, with the charts screen
  const charts = await browser.newPage({ viewport: { width: 1400, height: 875 } }), raw = (name) => data(path.join(RAW, name));
  const style = `<style>body{margin:0;width:1400px;height:875px;display:flex;justify-content:center;align-items:flex-start;gap:70px;overflow:hidden;font:500 19px system-ui}img{display:block}.phone{margin-top:70px;border:12px solid #0a1210;border-radius:58px;overflow:hidden;box-shadow:0 30px 70px #0006}.phone+.phone{margin-top:150px}.phone img{width:400px}.android{border-radius:42px}.window{margin-top:80px;width:1180px;border-radius:16px;overflow:hidden;box-shadow:0 30px 70px #0007}.bar{height:46px;background:#e9edeb;color:#33413b;display:flex;gap:9px;align-items:center;padding:0 18px}.bar i{width:14px;height:14px;border-radius:7px;background:#b9c3be}.bar span{margin:auto;padding:5px 20px}.web .bar span{background:#fff;border-radius:9px;width:560px;text-align:center}.window img{width:100%}</style>`;
  const take = async (name, back, html) => { await charts.setContent(`${style}<body style="background:${back}">${html}`); await charts.waitForTimeout(400); await webp("data:image/png;base64," + (await charts.screenshot()).toString("base64"), name + "-charts", 1400); };
  const phones = (name) => `<div class="phone ${name}"><img src="${raw(name + "-charts.png")}"></div><div class="phone ${name}"><img src="${raw(name + "-charts-dark.png")}"></div>`;
  await take("android", "linear-gradient(120deg,#0b6e4f,#12324a)", phones("android")); await take("ios", "linear-gradient(120deg,#33507e,#5a2f63)", phones("ios"));
  await take("desktop", "linear-gradient(120deg,#8a5300,#7a2536)", `<div class=window><div class=bar><i></i><i></i><i></i><span>Weft sample</span></div><img src="${raw("desktop/charts.png")}"></div>`);
  await take("web", "linear-gradient(120deg,#0f6b78,#1b3a6b)", `<div class="window web"><div class=bar><i></i><i></i><i></i><span>localhost:8098</span></div><img src="${raw("web-charts.png")}"></div>`);
  await browser.close();
})().catch((e) => { console.error(e); process.exit(1); });
