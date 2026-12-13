import { CheckCircle2, Cpu, GitBranch, PackageCheck, ShieldCheck, Smartphone, Sparkles } from 'lucide-react';

export default function App() {
  return (
    <div className="min-h-screen bg-[#FAF7F2] text-[#191816] antialiased selection:bg-[#D94626]/20">
      <div className="mx-auto max-w-4xl px-6 py-12 md:py-16">
        <header className="flex flex-col gap-6 border-b border-[#E5DDD0] pb-10 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex items-center gap-5">
            <img
              src="/oddly-icon-512.png"
              alt="Oddly launcher icon"
              className="h-20 w-20 rounded-2xl shadow-lg ring-1 ring-black/10"
            />
            <div>
              <p className="text-xs font-semibold tracking-[0.18em] text-[#D94626] uppercase">
                Native Android · com.granvia536.oddly
              </p>
              <h1 className="mt-1 font-serif text-4xl font-bold tracking-tight">Oddly</h1>
              <p className="mt-1 text-sm text-[#5D574F]">
                Personalised curiosity magazine powered 100% on-device by Gemma 3 1B &amp; LiteRT-LM
              </p>
            </div>
          </div>

          <div className="inline-flex items-center gap-2 self-start rounded-xl border border-[#2B5B4E]/25 bg-[#2B5B4E]/10 px-4 py-2 text-xs font-semibold text-[#2B5B4E] sm:self-center">
            <PackageCheck className="h-4 w-4" />
            Release Ready · v1.0.0
          </div>
        </header>

        <main className="mt-10 grid gap-6 md:grid-cols-2">
          <section className="rounded-2xl border border-[#E5DDD0] bg-white p-6 shadow-xs">
            <div className="flex items-center gap-2.5 text-[#D94626]">
              <Smartphone className="h-5 w-5" />
              <h2 className="font-serif text-xl font-semibold text-[#191816]">Launcher Icon Added</h2>
            </div>
            <p className="mt-2 text-sm leading-relaxed text-[#5D574F]">
              Your uploaded Oddly emblem has been packaged across all Android densities and adaptive layers in{' '}
              <code className="rounded bg-[#F0EAE0] px-1.5 py-0.5 text-xs">android/app/src/main/res/</code>.
            </p>
            <div className="mt-5 flex items-center gap-4">
              <div className="flex flex-col items-center gap-1.5">
                <img src="/oddly-icon-512.png" alt="Adaptive squircle icon" className="h-14 w-14 rounded-xl" />
                <span className="text-[11px] font-medium text-[#5D574F]">Squircle</span>
              </div>
              <div className="flex flex-col items-center gap-1.5">
                <img src="/oddly-icon-512.png" alt="Round icon" className="h-14 w-14 rounded-full object-cover" />
                <span className="text-[11px] font-medium text-[#5D574F]">Round</span>
              </div>
              <div className="text-xs leading-relaxed text-[#5D574F]">
                <div>• <code className="text-[#191816]">mipmap-anydpi-v26</code> adaptive XML</div>
                <div>• <code className="text-[#191816]">mdpi → xxxhdpi</code> legacy PNGs</div>
                <div>• <code className="text-[#191816]">512×512</code> Play Store listing icon</div>
              </div>
            </div>
          </section>

          <section className="rounded-2xl border border-[#E5DDD0] bg-white p-6 shadow-xs">
            <div className="flex items-center gap-2.5 text-[#2B5B4E]">
              <Cpu className="h-5 w-5" />
              <h2 className="font-serif text-xl font-semibold text-[#191816]">On-Device Architecture</h2>
            </div>
            <ul className="mt-3 space-y-2.5 text-sm text-[#5D574F]">
              <li className="flex items-start gap-2">
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-[#2B5B4E]" />
                <span>Kotlin 2.4.0, Jetpack Compose &amp; Material 3 (arm64-v8a tuned for Redmi Note 12 Pro+)</span>
              </li>
              <li className="flex items-start gap-2">
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-[#2B5B4E]" />
                <span>Google LiteRT-LM 0.20.1 with local Gemma 3 1B INT4 (.litertlm) &amp; CPU/GPU fallback</span>
              </li>
              <li className="flex items-start gap-2">
                <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-[#2B5B4E]" />
                <span>Room local database, WorkManager RSS sync &amp; multidimensional taste engine</span>
              </li>
            </ul>
          </section>

          <section className="rounded-2xl border border-[#E5DDD0] bg-white p-6 shadow-xs md:col-span-2">
            <div className="flex items-center gap-2.5 text-[#D94626]">
              <GitBranch className="h-5 w-5" />
              <h2 className="font-serif text-xl font-semibold text-[#191816]">Publishing &amp; CI Release Pipeline</h2>
            </div>
            <p className="mt-2 text-sm leading-relaxed text-[#5D574F]">
              This container is a lightweight web runtime without the memory needed to run Android Gradle + R8 locally, so{' '}
              <code className="rounded bg-[#F0EAE0] px-1.5 py-0.5 text-xs">.github/workflows/android-build.yml</code> is
              configured to test, lint, and package both the debug APK and signed Play Store release bundle (<code>.aab</code>).
            </p>
            <div className="mt-4 grid gap-4 sm:grid-cols-2">
              <div className="rounded-xl bg-[#FAF7F2] p-4 ring-1 ring-[#E5DDD0]">
                <div className="flex items-center gap-2 text-xs font-semibold tracking-wider text-[#191816] uppercase">
                  <Sparkles className="h-4 w-4 text-[#D94626]" />
                  GitHub Releases (APK + AAB)
                </div>
                <p className="mt-1.5 text-xs leading-relaxed text-[#5D574F]">
                  Push to <code className="text-[#191816]">main</code> or tag <code className="text-[#191816]">v1.0.0</code> to
                  run unit tests, Android lint, and publish <code>app-debug.apk</code>, <code>app-release.apk</code>, and{' '}
                  <code>app-release.aab</code> automatically.
                </p>
              </div>
              <div className="rounded-xl bg-[#FAF7F2] p-4 ring-1 ring-[#E5DDD0]">
                <div className="flex items-center gap-2 text-xs font-semibold tracking-wider text-[#191816] uppercase">
                  <ShieldCheck className="h-4 w-4 text-[#2B5B4E]" />
                  Play Store Signing Secrets
                </div>
                <p className="mt-1.5 text-xs leading-relaxed text-[#5D574F]">
                  Add <code>ANDROID_KEYSTORE_BASE64</code>, <code>ANDROID_KEYSTORE_PASSWORD</code>,{' '}
                  <code>ANDROID_KEY_ALIAS</code>, and <code>ANDROID_KEY_PASSWORD</code> in GitHub repository secrets for
                  signed release bundles. Fastlane metadata is ready under{' '}
                  <code>android/fastlane/metadata/android/en-US/</code>.
                </p>
              </div>
            </div>
          </section>
        </main>
      </div>
    </div>
  );
}
