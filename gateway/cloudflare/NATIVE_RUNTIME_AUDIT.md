# Audit Runtime Native — Cloudflare Phase 2

Baseline `0a8ff23`; bukti APK dan diagnostik preview `ce1553d`. Dokumen ini membezakan audit sumber, fixture terkawal dan acceptance telefon sebenar. Tiada production cutover dalam fasa ini.

## Ownership dan execution path

```
Main Chat (ChatViewModel)
  -> ChatContextRecall + ChatDerivedContextCoordinator + UnifiedContextEngine (memori)
  -> AksaraBrain (pengetahuan produk, E5 + lexical)
  -> ChatInferencePayloadBuilder / NativeRequestPolicy
  -> ChatInferenceTransport / ChatApi / PublicInferenceEngine
  -> gateway/cloudflare/worker.mjs (preview IP/origin admission)
  -> aksara-native-stream.mjs (NDJSON, heartbeat, absolute deadline)
  -> aksara-native-chat.js (shared native intent/route/prompt)
  -> aksara-native-runtime-v5.js (observed health and routing)
  -> aksara-native-provider-router.js + lib/aksara-ilmu.js (quota/admission/ILMU wire)
  -> SSE / NDJSON -> ChatInferenceReducer -> Intelligence Inspector
  -> optional typed handoff, only after transport scheduler releases
     -> AksaraNativeSystemBridge (v6 local tool observations / Deep Research)
     -> AutonomousWorkspace / AutonomousCore (v25 project and artifact runner)
```

v6 dan v25 ialah identiti hasil laluan Android, bukan model ILMU dan bukan timer global Main Chat. Audit sumber tidak menemui runtime v26 berasingan yang aktif pada baseline. Had khusus Deep Research (240s total/60s angle/45s synthesis) dan projek (45/90/150s) perlu dinilai mengikut jenis kerja; tidak digantikan dengan had Main Chat secara pukal.

## Punca yang disahkan

- Worker pra-flag `fetch_redirect_error` gagal sebelum outbound apabila router menggunakan `redirect:"error"`. Reproduksi workerd menunjukkan TypeError; tidak ikut redirect dan tidak dedahkan token. Deployment/log transaksi live ialah pengesahan berasingan.
- APK biasa Source CI tidak memasukkan `aksaraPreviewGateway`, jadi masih Netlify. Artifact `aksara-cloudflare-preview-apks` dibina berasingan, dengan bytecode DEX, manifest .dev, debug signature dan SHA provenance. Release tetap Netlify.
- Cloudflare envelope 330,000ms, ditolak overhead ingress/serialization dan ruang settlement, jadi deadline inference sebenar sekitar 327,000ms. Android preview call 350,000ms, collection 370,000ms; heartbeat 8s. Nilai sebenar dicatat melalui request UUID dan Worker version ID. `Initial cutoff` ialah terminal pertama; `Final cutoff` membezakan hasil selepas sambungan.
- Baseline preview ordinary unified ILMU memakai cap 12s *sebelum* header; accepted streaming baru mendapat masa lanjut. Laluan buffered (termasuk exact suffix dan unresolved intent) memakai 18s. Mock header 20s menghasilkan HTTP503 di 18.055s pada baseline walaupun outer preview 327s. Pembetulan hanya laluan chat ILMU preview, kekalkan reserve fallback/recovery serta output/ledger/security. Structured action/JSON tidak dipaparkan sebelum disahkan. Netlify dan classifier budget kekal.
- Fixture 60/120/300s terdahulu menerima header segera dan `nativeIntentResolved:true`; bukan payload Android unified. Regression baru menangguhkan HTTP headers 14s dan exact suffix 20s tanpa live inference, memastikan model yang sama dan satu permintaan. Real GLM/phone masih acceptance gate.

## Context dan memori

Pertanyaan 72 bytes, history 0, dispatch 20,853 bytes menunjukkan kira-kira 20,781 bytes system text untuk ukuran itu, bukan 20KB saved memory dan bukan 20,853ms. Canonical Brain core 3,993 bytes, persona 4,661 bytes; action contract dan conditional sections menambah bahagian lain. Ujian byte sebenar mendapati ILMU `shape` menambah search-policy text selepas dispatch metrics lama diukur. Ukur selepas adapter shaping, dan asingkan assembled system, action, product knowledge dan augmentation (tanpa log kandungan). Jangan memotong identiti, security atau memory semata-mata mengecilkan nombor.

Archive chat baharu menyimpan prompt semasa + placeholder belum lengkap terlebih dahulu; kedua-duanya bukan corpus recall. Semak selepas exclusion dan eligibility sebenar, skip encoder apabila tiada pasangan/nota sah. Local ONNX blocking tidak dapat dipreempt oleh coroutine deadline; optional ranker perlu melepaskan caller mengikut budget tanpa membuka lock semasa native operation sebenarnya masih berjalan. Canonical notes/skills, recall sejarah, privacy, product lexical fallback dan penghapusan sumber kekal. Bezakan empty, not-ready, timeout, unavailable dan ranked. Rekod 5,644ms/0 matches tidak membuktikan adanya hasil ranking atau punca cold start tertentu.

## Ketepatan native v6/v25

Preserve partial sources dan synthesis tetapi jangan label complete; simpan partial flag/reason dalam checkpoint, tandakan artifact partial/unverified dan completion counter dengan tepat. Public research Adaptive mesti melakukan grant public standalone yang sebenar, bukan menyerahkan orchestration prompt panjang sebagai query. Kekalkan had query 180 aksara dan privacy filter; jika topik + angle tidak muat, perlu query yang lebih padat, jangan potong secara senyap atau hantar data private. Esei biasa bukan Deep Research atau project artifact; klasifikasi semantik, bukan keyword routing.

## Acceptance

- Controlled runtime, source/Android CI, real DEX debug configuration, live Worker version/UUID and phone short/essay/Thinking Mode are separate.
- One paid gateway at a time, existing Cloudflare RM20/month and ILMU RM100 allocation (daily/per-IP RM20, weekly RM50, monthly RM80, RM20 reserve). No quota/reset/model or credential/security bypass. No merge, release or production routing change until owner approval.
