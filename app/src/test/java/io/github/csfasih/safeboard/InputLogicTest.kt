package io.github.csfasih.safeboard

import io.github.csfasih.safeboard.ime.InputLogic
import io.github.csfasih.safeboard.ime.InputRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputLogicTest {
    @Test fun correctsTyposOnSpace() = assertEquals("the quick brown ", TypingRig().type("teh quixk brpwn ").text)

    @Test fun correctsBeforePunctuation() = assertEquals("I don't, really. ", TypingRig().type("i dont, realky. ").text)

    @Test fun leavesUnknownNamesAlone() = assertEquals("my name is Fasih ", TypingRig().type("my name is Fasih ").text)

    @Test fun capitalisesNames() = assertEquals("we met in London and Karachi on Monday ", TypingRig().type("we met in london and karachi on monday ").text)

    @Test fun keepsFamiliarWordsAlone() = assertEquals("chicken biryani with raita ", TypingRig().type("chicken biryani with raita ").text)

    @Test fun addsMissingSpace() = assertEquals("thank you ", TypingRig().type("thankyou ").text)

    @Test fun backspaceAfterCorrectionRestoresTypedWord() {
        val rig = TypingRig().type("teh ")
        assertEquals("the ", rig.text)
        rig.type("<")
        assertEquals("teh", rig.text)
        rig.type(" ")
        assertEquals("a restored word is not corrected again", "teh ", rig.text)
    }

    @Test fun backspaceEditsCurrentWord() = assertEquals("hel", TypingRig().type("hello<<").text)

    @Test fun backspaceDeletesCommittedText() = assertEquals("hello", TypingRig().type("hello <").text)

    @Test fun doubleSpaceMakesFullStop() = assertEquals("hello. ", TypingRig().type("hello").type("  ", rushed = true).text)

    @Test fun slowDoubleSpaceStaysTwoSpaces() = assertEquals("hello  ", TypingRig().type("hello  ").text)

    @Test fun urduFullStop() {
        val rig = TypingRig("ur", rules = InputRules(fullStop = "۔"))
        assertEquals("ہیلو۔ ", rig.type("ہیلو").type("  ", rushed = true).text)
    }

    @Test fun pickingSuggestionReplacesWordAndAddsSpace() {
        val rig = TypingRig().type("tomor")
        assertTrue(rig.strip.items.any { it.text == "tomorrow" })
        rig.pick("tomorrow")
        assertEquals("tomorrow ", rig.text)
    }

    @Test fun punctuationTakesTheAutomaticSpace() {
        val rig = TypingRig().type("tomor")
        rig.pick("tomorrow")
        assertEquals("tomorrow, ", rig.type(",").text)
        assertEquals("tomorrow, he", rig.type("he").text)
    }

    @Test fun punctuationKeepsTypedSpace() = assertEquals("yes , ", TypingRig().type("yes , ").text)

    @Test fun predictionsFollowEachOther() {
        val rig = TypingRig().type("how ")
        assertTrue("are" in rig.predictions)
        rig.pick("are")
        assertEquals("you", rig.predictions.first())
        rig.pick("you")
        assertEquals("how are you ", rig.text)
    }

    @Test fun typingAfterAWordContinuesIt() {
        val rig = TypingRig().type("hello world ")
        rig.tap(11)
        rig.type("s ")
        assertEquals("hello worlds  ", rig.text)
    }

    @Test fun tappingAWordOffersReplacements() {
        val rig = TypingRig(rules = InputRules(autocorrect = false)).type("i saw a ")
        rig.editor.commit("hosue there")
        rig.report(8)
        rig.tap(10)
        assertTrue(rig.strip.items.any { it.text == "house" })
        rig.pick("house")
        assertEquals("i saw a house there", rig.text.replace("I", "i"))
    }

    @Test fun movingTheCursorEndsComposing() {
        val rig = TypingRig().type("hello wor")
        rig.tap(2)
        assertFalse(rig.logic.isComposing)
        assertEquals("hello wor", rig.text)
        rig.type("x")
        assertEquals("hexllo wor", rig.text)
    }

    @Test fun belatedUpdatesDoNotDisturbFastTyping() {
        val rig = TypingRig()
        // Android reports positions late and in bulk while the user is already further ahead.
        for (c in "hello") { rig.logic.type(c.toString(), null) }
        rig.logic.onSelectionChanged(0, 1, 1, 0, 1)
        rig.logic.onSelectionChanged(1, 3, 3, 0, 3)
        assertTrue(rig.logic.isComposing)
        rig.logic.onSelectionChanged(3, 5, 5, 0, 5)
        assertEquals("hello", rig.logic.composingText)
    }

    @Test fun glidingAddsSpacesBetweenWords() {
        val rig = TypingRig()
        rig.glide("hello")
        rig.glide("world")
        assertEquals("hello world", rig.text)
        rig.type("<")
        assertEquals("a swiped word is deleted as a whole", "hello ", rig.text)
    }

    @Test fun glideAlternativeReplacesWord() {
        val rig = TypingRig()
        rig.glide("great")
        rig.pick("greatest")
        assertEquals("greatest ", rig.text)
    }

    @Test fun typingAfterGlideStartsNewWord() {
        val rig = TypingRig()
        rig.glide("good")
        assertEquals("good mo", rig.type("mo").text)
    }

    @Test fun emojiFollowsTheWord() {
        val rig = TypingRig().type("happy")
        rig.logic.pickEmoji("😊")
        assertEquals("happy 😊 ", rig.text)
    }

    @Test fun emojiIsDeletedAsAWhole() {
        for (e in listOf("😊", "👍🏽", "👨‍👩‍👧", "🇵🇰", "❤️")) {
            val rig = TypingRig()
            rig.editor.commit("a$e")
            rig.report(0)
            assertEquals(e, "a", rig.type("<").text)
        }
    }

    @Test fun deleteWordRemovesOneWord() {
        val rig = TypingRig().type("one two three ")
        rig.logic.deleteWord()
        assertEquals("one two ", rig.text)
    }

    @Test fun learnsNewWords() {
        val rig = TypingRig()
        repeat(3) { rig.type("ask Zorblaxia now ") }
        rig.type("ask Zorb")
        assertTrue(rig.strip.items.map { it.text }.toString(), rig.strip.items.any { it.text == "Zorblaxia" })
    }

    @Test fun learnsPersonalPhrases() {
        val rig = TypingRig()
        repeat(3) { rig.type("love karachi biryani ") }
        rig.type("love karachi ")
        assertTrue(rig.predictions.toString(), rig.predictions.take(3).any { it == "biryani" })
    }

    @Test fun typosAreNotLearnedWhenCorrectionIsOff() {
        val rig = TypingRig()
        rig.options = io.github.csfasih.safeboard.engine.SuggestOptions(autocorrect = false)
        repeat(3) { rig.type("teh ") }
        assertEquals("teh teh teh ", rig.text)
        assertFalse(rig.engine.isKnown("teh"))
    }

    @Test fun privateFieldsAreNotLearned() {
        val rig = TypingRig(rules = InputRules(learn = false))
        repeat(4) { rig.type("secretword ") }
        assertTrue(rig.engine.history.isEmpty)
    }

    @Test fun withoutSuggestionsTextGoesStraightIn() {
        val rig = TypingRig(rules = InputRules(suggest = false)).type("teh pw1 ")
        assertEquals("teh pw1 ", rig.text)
        assertFalse(rig.logic.isComposing)
    }

    @Test fun enterPerformsActionAfterCorrection() {
        val rig = TypingRig().type("helo")
        rig.logic.enter(4)
        assertEquals(listOf(4), rig.editor.actions)
        assertEquals("hello", rig.text)
    }

    @Test fun frenchElision() {
        val rig = TypingRig("fr").type("l'amout ")
        assertEquals("l'amour ", rig.text)
    }

    @Test fun graphemes() {
        assertEquals(1, InputLogic.lastCharacterLength("abc"))
        assertEquals(1, InputLogic.lastCharacterLength("کتاب"))
        assertEquals(1, InputLogic.lastCharacterLength("की"))
        assertEquals(2, InputLogic.lastCharacterLength("😀"))
    }
}
