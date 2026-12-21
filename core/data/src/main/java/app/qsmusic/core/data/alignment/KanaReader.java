package app.qsmusic.core.data.alignment;

import com.atilika.kuromoji.TokenBase;
import com.atilika.kuromoji.TokenizerBase;
import com.atilika.kuromoji.dict.Dictionary;
import com.atilika.kuromoji.viterbi.TokenFactory;
import com.atilika.kuromoji.viterbi.ViterbiNode;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;

final class KanaReader extends TokenizerBase {
    private static final class Word extends TokenBase {
        Word(int id, String surface, ViterbiNode.Type type, int position, Dictionary dictionary) {
            super(id, surface, type, position, dictionary);
        }
    }

    private static final class Config extends Builder {
        Config(File directory) {
            totalFeatures = 9;
            readingFeature = 7;
            partOfSpeechFeature = 0;
            resolver = name -> new ByteArrayInputStream(Files.readAllBytes(new File(directory, name).toPath()));
            tokenFactory = (TokenFactory<Word>) Word::new;
        }
        @Override public KanaReader build() { return new KanaReader(this); }
    }

    private KanaReader(Config config) { configure(config); }

    static KanaReader load(File directory) { return new Config(directory).build(); }

    String reading(String text) {
        StringBuilder result = new StringBuilder();
        for (Word part : this.<Word>createTokenList(text)) {
            String[] fields = part.getAllFeaturesArray();
            String reading = fields.length > 7 && !fields[7].equals("*") ? fields[7] : part.getSurface();
            for (int i = 0; i < reading.length(); i++) {
                char c = reading.charAt(i);
                result.append(c >= 'ァ' && c <= 'ヶ' ? (char)(c - 96) : c);
            }
        }
        return result.toString();
    }
}
