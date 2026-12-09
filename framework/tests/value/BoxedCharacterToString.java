import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.StringVal;

/** Test of converting a {@code Character} with a known value to a string. */
public class BoxedCharacterToString {

  void characterToString(@IntVal(65) Character c) {
    // c is a reference, so it might be null.
    @StringVal({"A", "null"}) String result = "" + c;
    @ArrayLen({1, 4}) String lengthResult = "" + c;
    // :: error: [assignment]
    @StringVal({"65", "null"}) String wrong = "" + c;
  }

  void characterRangeToString(@IntRange(from = 65, to = 66) Character c) {
    @StringVal({"A", "B", "null"}) String result = "" + c;
    @ArrayLen({1, 4}) String lengthResult = "" + c;
  }

  // The range has too many values to enumerate, so concatenation computes lengths rather than
  // strings.
  void largeCharacterRangeToString(@IntRange(from = 65, to = 90) Character c) {
    @ArrayLen({1, 4}) String lengthResult = "" + c;
  }
}
