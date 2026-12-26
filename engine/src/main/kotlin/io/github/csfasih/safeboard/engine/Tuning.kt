package io.github.csfasih.safeboard.engine

/**
 * Weights of the decoder. All costs are negative log probabilities in nats. Defaults were tuned with
 * the evaluation harness in `:tools` on held-out text, simulated touches and recorded swipes.
 */
class Tuning {
    // Tapping
    var sigmaX = 0.42f
    var sigmaY = 0.40f
    var layerMismatch = 2.0f
    var anySubstitution = 7.0f
    var soundAlike = 5.0f
    var extraKey = 5.2f
    var extraRepeatedKey = 3.6f
    var missingKey = 5.2f
    var missingDouble = 2.8f
    var transposition = 4.2f
    var missingSpace = 6.5f
    var firstLetterEdit = 1.5f
    var languageWeight = 0.85f
    var beamWidth = 110
    var beamSlack = 11f

    // Completions
    var completionBase = 0.6f
    var completionPerLetter = 0.35f
    var endingBase = 5.0f
    var endingPerLetter = 2.5f

    // Spelling details that the folded search ignores
    var accentMissing = 0.35f
    var accentMissingOwnKey = 1.6f
    var accentWrong = 3.0f
    var caseAdded = 0.3f

    // Autocorrection
    var unknownBase = 5.5f
    var unknownPerLetterWeight = 1.0f
    var marginUnknown = 1.6f
    var marginKnown = 5.5f
    var unfinishedMargin = 4f
    var nameTrust = 6f
    var longWordDoubt = 1f
    var manyEdits = 0.6f
    var manyEditsFrom = 8f

    // Gliding
    var glideSigmaX = 0.55f
    var glideSigmaY = 0.38f
    var glideDetour = 1.6f
    var glideBend = 1.0f
    var glideEnds = 2.0f
    var glideLanguageWeight = 1.0f
    var glideShapeWeight = 1.7f
    var glideBeamWidth = 200
    var glideRepeat = 0.3f
}
