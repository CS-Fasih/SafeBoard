# Language data

Each language is one file, `app/src/main/assets/lang/<tag>.sbd`. It contains a vocabulary, a trie for searching it and a pruned trigram language model. The app memory-maps the file from the APK, so nothing is unpacked. The format is defined in [`LanguagePack.kt`](../engine/src/main/kotlin/io/github/csfasih/safeboard/engine/LanguagePack.kt).

The files are generated. To rebuild them, put the source data in a folder:

```
data/
  text/<name>.txt     one sentence or paragraph per line, UTF-8
  aosp/<lang>.gz      AOSP word lists (*_wordlist.combined.gz)
  freq/<lang>.tsv     word<TAB>rarity in centibels, exported from wordfreq
```

`tools/build_all.sh` lists which files each language uses. Then run:

```
./gradlew :tools:installDist
tools/build_all.sh data app/src/main/assets/lang        # everything
tools/build_all.sh data app/src/main/assets/lang en ur  # some languages
```

English needs about 5 GB of heap (`JAVA_OPTS=-Xmx5500m`); the others need less.

## What the builder does

1. Counts words and their capitalisation away from sentence starts, so `London` keeps its capital and `the` does not gain one.
2. Picks the vocabulary: curated words, plus frequent words that do not look like a misspelling of a much more common one. Words in `tools/data/<tag>_extra.txt` are always included.
3. Estimates an interpolated trigram model with absolute discounting, keeps the n-grams that improve predictions most, and renormalises.

## Sources

| Source | Licence | Used for |
|---|---|---|
| [AOSP LatinIME word lists](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/) | Apache 2.0 | curated spellings, offensive word flags, common misspellings |
| [wordfreq](https://github.com/rspeer/wordfreq) | CC BY-SA 4.0 | word frequencies |
| [OpenSubtitles 2018 (OPUS)](https://opus.nlpl.eu/OpenSubtitles-v2018.php) | see opensubtitles.org | conversational text |
| [Webis-TLDR-17](https://huggingface.co/datasets/webis/tldr-17) | CC BY 4.0 | English forum posts |
| [FineWeb 2](https://huggingface.co/datasets/HuggingFaceFW/fineweb-2) | ODC-By | web text for languages with few subtitles |
| [Roman-Urdu-Parl](https://huggingface.co/datasets/Mavkif/Roman-Urdu-Parl-split) | Apache 2.0 | Urdu and Roman Urdu |
| [RomanUrdu NLP Sentiment Corpus](https://huggingface.co/datasets/Khubaib01/RomanUrdu-NLP-Sentiment-Corpus) | Apache 2.0 | Roman Urdu chat messages |

The language packs hold only statistics and are available under CC BY-SA 4.0.

## Measuring quality

```
tools eval --pack en.sbd --task predict --text heldout.txt
tools eval --pack en.sbd --task type --text heldout.txt
tools eval --pack en.sbd --task spell --pairs misspellings.txt
tools eval --pack en.sbd --task glide --swipes dev.jsonl
```

`tools` is `tools/build/install/tools/bin/tools`. Add `--vary name=a,b,c` to compare values of any field in [`Tuning.kt`](../engine/src/main/kotlin/io/github/csfasih/safeboard/engine/Tuning.kt), and `--examples 20` to print failures. Glide typing is evaluated on real swipes from the [FUTO swipe data set](https://huggingface.co/datasets/futo-org/swipe.futo.org) (MIT).

## Emoji

`tools/build_emoji.py` builds `app/src/main/assets/emoji` from Unicode's `emoji-test.txt` and the `cldr-annotations-full` and `cldr-annotations-derived-full` npm packages.
