Closes #<issue>
Ported from WeBuddhist-app@<short hash>

## Summary
<One or two sentences: what the app does now and where the data comes from (new endpoints or not).>
1. **<Part one>**: <one line>.
2. **<Part two>**: <one line>.

---

## 1. <Part one>

### What changed
- <Module, model or API change, with `ClassNames`, `:module:names` and `GET /endpoints`.>
- **<UI surface>**: <what the user sees now>.
- <Edge cases and error paths.>

### Changed from Flutter
- <Behaviour deliberately different from the Flutter app, and why.>

### Acceptance criteria
- [x] <criterion from the issue>
- [x] <criterion from the issue>
- [ ] <criterion not done> (<why>)

### Screenshots
<API and data the shots were taken on.>

| <Caption> | <Caption> | <Caption> |
|---|---|---|
| ![<alt>](/abs/path/one.png) | ![<alt>](/abs/path/two.png) | ![<alt>](/abs/path/three.png) |

---

## 2. <Part two>

### What changed
- ...

### Acceptance criteria
- [x] ...

---

## Testing
- Unit tests for:
  - <area> (ported from `test/<path>` in Flutter);
  - <area>.
- `./gradlew checkModuleGraph assembleDebug testDebugUnitTest lintDebug` passes (<n> tests).
- Checked on <device> against the <dev/staging/prod> API, installed over the Flutter app: <yes/no>.

## Notes
- <New string keys needing Tolgee review, follow-ups, known gaps, versionCode, merge state against `develop`.>
