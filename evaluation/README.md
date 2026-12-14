# CareFlow AI evaluation

The fixtures in this directory are fictional. No patient or caregiver records are real.

`reply-cases.json` is the versioned acceptance set for interpreting caregiver replies. Each case has an expected intent, expected review flag, and conditions. The evaluation runner must report exact numerator and denominator for intent accuracy and false acceptance, including provider/model and prompt versions. It must not silently drop errors.

`policy-cases.json` is the retrieval set. Each answerable query names the expected agency, active document version, and passage. An unanswerable or cross-agency query must abstain. Report recall at a fixed top-k, citation validity, unsupported claims, and agency leakage.

These are initial fixtures, not measured results. Add adversarial and realistic cases before release. Never claim accuracy from this file alone.
