import org.checkerframework.common.value.qual.ArrayLen;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.PolyValue;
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
    // :: error: [assignment]
    @ArrayLen(1) String wrongNonNull = "" + c;
    // :: error: [assignment]
    @ArrayLen(4) String wrongNull = "" + c;
  }

  void unrefinedCharacterToString(Character c) {
    // The value of c is unknown, but its string representation has length 1 (or 4, for "null").
    @ArrayLen({1, 4}) String result = "" + c;
  }

  void characterOnLeft(@IntVal(65) Character c) {
    @StringVal({"Ax", "nullx"}) String result = c + "x";
    // :: error: [assignment]
    @StringVal({"65x", "nullx"}) String wrong = c + "x";
  }

  void compoundAssignment(@IntVal(65) Character c) {
    String s = "x";
    s += c;
    // The Value Checker treats s, like any String variable, as possibly null.
    @StringVal({"xA", "xnull", "nullA", "nullnull"}) String result = s;
    // :: error: [assignment]
    @StringVal({"x65", "xnull", "null65", "nullnull"}) String wrong = s;
  }

  void polyCharacterToString(@PolyValue Character c) {
    // The value of c is unknown, so the result is not always "null".
    // :: error: [assignment]
    @StringVal("null") String result = "" + c;
  }

  void polyCharToString(@PolyValue char c) {
    // :: error: [assignment]
    @StringVal("null") String result = "" + c;
  }
}
