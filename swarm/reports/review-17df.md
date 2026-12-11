# Review of t261211-2009-17df (HI/KN seed sentence templates)

Note: the task brief says `task/t261211-17df`. The real branch is `origin/task/t261211-2009-17df`, one commit (`bc13991`). It is the only branch matching 17df, so I reviewed it.

## Scope
- The diff vs `origin/main` touches exactly 3 files:
  - `android/app/src/main/kotlin/com/lazarus/app/data/VocabRepository.kt` (M)
  - `android/app/src/test/kotlin/com/lazarus/app/VocabTemplateTest.kt` (A)
  - `swarm/reports/t261211-2009-17df.md` (A)
- No changes to `android/core-contracts/`, root Gradle, dependency versions, shared assets or `icu_vocab_v1.json` (checked with `git diff --quiet`). No binaries or secrets.
- Minor: `VocabRepository.kt` gains a stray extra blank line before `WORD_HI`.

## Tests
- Detached worktree at the branch tip, run from `android/`.
- Command: `$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-25.0.5.10002-hotspot'; $env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"; .\gradlew.bat :app:testDebugUnitTest --console=plain`
- Result: BUILD SUCCESSFUL (1m 54s).
- JUnit XML totals: 72 tests, 0 failures, 0 errors, 0 skipped, across 10 classes. That includes `VocabTemplateTest` (1/1) and `VocabRepositoryTest` (2/2).
- I also checked all 40 canonical seeds in `icu_vocab_v1.json` against the `EXACT_HI` and `EXACT_KN` keys. None are missing.
- The new test checks only for non-blank output, no `{}` placeholders, and no Latin letters in HI/KN output. It does not check translation quality.

## Language spot-check
Most entries read naturally and keep the original meaning, with nothing invented. Examples:
- Hindi: मुझे पानी चाहिए।, मेरी छाती में दर्द है।, कृपया डॉक्टर को बुलाइए।
- Kannada: ನನಗೆ ನೀರು ಬೇಕು., ನನ್ನ ಎದೆಯಲ್ಲಿ ನೋವಿದೆ., ದಯವಿಟ್ಟು ನರ್ಸ್ ಅವರನ್ನು ಕರೆಯಿರಿ.

Medical entries (pain in chest/head/throat/stomach, oxygen, suction, medicine, nurse, doctor) are faithful and do not shift the meaning or severity. I found no unsafe meaning.

Issues:
1. **Hindi gender-slash forms** (the one real defect). These strings are spoken or shown to caregivers:
   - `i feel tired` → "मैं थका/थकी हुआ/हुई हूँ।". This is ungrammatical. A TTS engine will read or garble the slashes.
   - `i want sleep` → "मैं सोना चाहता/चाहती हूँ।". It has the same slash problem, and it is inconsistent with `i need sleep` ("मुझे सोना है।").
   - Gender-neutral fixes: "मुझे थकान हो रही है।" and "मुझे सोना है।".
2. Nit, no change required: Kannada `i feel better` ("ಈಗ ನನಗೆ ಪರವಾಗಿಲ್ಲ.") means roughly "I'm okay now", which is acceptable. Kannada `i feel hot` ("ಬಿಸಿಯಾಗುತ್ತಿದೆ") is pre-existing. "ಸೆಕೆಯಾಗುತ್ತಿದೆ" is more idiomatic for feeling hot, but I did not hold the review on it.
3. The author's report says naturalness was not checked by a native speaker, and neither was mine. A native Hindi and Kannada review is still needed before any clinical demo.

VERDICT: REJECT - replace the slash-gender Hindi strings for "i feel tired" and "i want sleep" with gender-neutral forms (e.g. "मुझे थकान हो रही है।", "मुझे सोना है।"). Remove the stray blank line. Everything else passes.
