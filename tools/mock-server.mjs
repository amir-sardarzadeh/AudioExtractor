// Stands in for OpenAI and Google so that transcripts can be tested without keys or costs.
// Checks requests as strictly as the documentation describes them and prints one JSON line for each.
// Usage: node tools/mock-server.mjs <folder with google-key.json> [port]
import { createServer } from "node:http";
import { createPublicKey, verify } from "node:crypto";
import { readFileSync, writeFileSync, mkdirSync } from "node:fs";
import { join } from "node:path";

const folder = process.argv[2];
const port = Number(process.argv[3] ?? 8765);
const account = JSON.parse(readFileSync(join(folder, "google-key.json"), "utf8"));
const publicKey = createPublicKey(account.private_key);
const uploads = join(folder, "uploads");
mkdirSync(uploads, { recursive: true });

const PIECES = ["سلام دوستان خوش امدید به برنامه", "امروز در باره ی [نامفهوم] صحبت میکنیم", "خیلی ممنون که گوش دادین"];
const jobs = new Map();
let heard = 0;
let busyAnswers = 1; // the first upload is told to slow down
let lostPolls = 1; // one poll gets a server error

const log = (entry) => console.log(JSON.stringify(entry));
const fail = (code, message, extra = {}, headers = {}) => ({ code, headers, body: { error: { message, ...extra } } });

async function openai(path, request, bytes) {
  const key = request.headers.authorization?.replace("Bearer ", "");
  if (key === "sk-broke") return fail(429, "No credit", { type: "insufficient_quota", code: "credit_balance_exhausted" });
  if (!key?.startsWith("sk-good")) return fail(401, "Incorrect API key provided", { code: "invalid_api_key" });

  if (path === "/v1/audio/transcriptions") {
    const form = await new Response(bytes, { headers: { "content-type": request.headers["content-type"] } }).formData();
    const file = form.get("file");
    const languages = form.getAll("languages[]");
    log({ call: "openai-speech", model: form.get("model"), languages, prompt: form.get("prompt"), file: file.name, type: file.type, size: file.size });
    if (form.get("model") !== "gpt-transcribe") return fail(400, "Unknown model");
    if (languages.includes("ku")) return fail(400, "Invalid value for 'languages[0]': unsupported language code 'ku'.");
    if (busyAnswers-- > 0) return fail(429, "Slow down", { type: "rate_limit_error", code: "slow_down" }, { "retry-after": "1" });
    writeFileSync(join(uploads, `openai-${file.name}`), Buffer.from(await file.arrayBuffer()));
    const number = Number(file.name.match(/\d+/)[0]);
    // About as much text as real speech gives: a sentence for every five seconds of 64 kbps sound.
    const sentences = Array.from({ length: Math.ceil(file.size / 40000) }, (_, i) => `${PIECES[i % 3]} ${number}-${i + 1}.`);
    return { code: 200, body: { text: sentences.join(" "), languages: [{ code: "fa" }] } };
  }
  if (path === "/v1/responses" && request.method === "POST") {
    const body = JSON.parse(bytes);
    const id = `resp_${jobs.size + 1}`;
    log({ call: "smooth", id, model: body.model, effort: body.reasoning?.effort, background: body.background, store: body.store, instructions: body.instructions.length, language: body.instructions.match(/recording is in ([^,]+)/)?.[1], input: body.input.length });
    if (body.model === "gpt-6.2-terra") return fail(400, "The requested model 'gpt-6.2-terra' does not exist.", { code: "model_not_found" });
    const work = (body.input.match(/<section>\n([\s\S]*)\n<\/section>/) ?? body.input.match(/<transcript>\n([\s\S]*)\n<\/transcript>/))[1];
    jobs.set(id, { polls: 0, model: body.model, text: body.model === "lazy" ? "خلاصه" : work.replaceAll("[نامفهوم]", "موسیقی کردی").replaceAll("امدید", "آمدید") });
    return { code: 200, body: { id, status: "queued", output: [], error: null } };
  }
  const [, id, action] = path.match(/^\/v1\/responses\/([^/]+)(\/cancel)?$/) ?? [];
  const job = jobs.get(id);
  if (!job) return fail(404, "Not found");
  if (action) {
    log({ call: "cancel", id });
    return { code: 200, body: { id, status: "cancelled", output: [] } };
  }
  if (lostPolls-- > 0) return fail(500, "Server error");
  const finished = ++job.polls >= (job.model === "slow" ? 1000 : 2);
  return { code: 200, body: finished
    ? { id, status: "completed", error: null, output: [{ type: "reasoning", summary: [] }, { type: "message", content: [{ type: "output_text", text: job.text }] }] }
    : { id, status: "in_progress", error: null, output: [] } };
}

function googleToken(bytes) {
  const form = new URLSearchParams(bytes.toString());
  const [header, claim, signature] = form.get("assertion").split(".");
  const claims = JSON.parse(Buffer.from(claim, "base64url"));
  const signed = verify("RSA-SHA256", Buffer.from(`${header}.${claim}`), publicKey, Buffer.from(signature, "base64url"));
  log({ call: "google-token", grant: form.get("grant_type"), signed, claims });
  if (!signed || claims.iss !== account.client_email) return { code: 400, body: { error: "invalid_grant", error_description: "Invalid JWT Signature." } };
  return { code: 200, body: { access_token: "ya29.mock", expires_in: 3599, token_type: "Bearer" } };
}

function googleSpeech(path, request, bytes) {
  if (request.headers.authorization !== "Bearer ya29.mock") return fail(401, "Request had invalid authentication credentials.");
  const body = JSON.parse(bytes);
  const sound = Buffer.from(body.content, "base64");
  const number = ++heard;
  writeFileSync(join(uploads, `google-${number}.mp3`), sound);
  log({ call: "google-speech", path, config: body.config, size: sound.length });
  return { code: 200, body: { results: [
    { alternatives: [{ transcript: `بەخێربێن بۆ بەرنامەکە ${number}` }], languageCode: "ckb-iq" },
    { alternatives: [{ transcript: "ئەمڕۆ باسی مۆسیقا دەکەین" }], languageCode: "ckb-iq" },
    {},
  ] } };
}

createServer(async (request, response) => {
  const parts = [];
  for await (const part of request) parts.push(part);
  const bytes = Buffer.concat(parts);
  let answer;
  try {
    const [, service, path] = request.url.match(/^\/([^/]+)(.*)$/);
    if (service === "openai") answer = await openai(path, request, bytes);
    else if (service === "google-token") answer = googleToken(bytes);
    else if (service.startsWith("google-")) answer = googleSpeech(request.url, request, bytes);
    else answer = fail(404, "Not found");
  } catch (error) {
    log({ call: "mock-error", url: request.url, error: String(error) });
    answer = fail(400, String(error));
  }
  response.writeHead(answer.code, { "content-type": "application/json", ...answer.headers });
  response.end(JSON.stringify(answer.body));
}).listen(port, () => log({ listening: port }));
