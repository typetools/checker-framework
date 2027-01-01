import org.checkerframework.common.value.qual.IntVal;
import org.checkerframework.common.value.qual.StringVal;

/** Test of converting a {@code Character} with a known value to a non-null string. */
public class BoxedCharacterToStringNonNull {

  void characterToString(@IntVal(65) Character c) {
    @StringVal("A") String result = "" + c;
    @StringVal("Ax") String leftResult = c + "x";
    // :: error: [assignment]
    @StringVal("65") String wrong = "" + c;
  }
}
