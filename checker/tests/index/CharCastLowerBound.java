import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.common.value.qual.IntRange;

// Every char is non-negative, so a cast to char is safe for the Lower Bound Checker whatever the
// operand's lower bound.  For example, (char) -1 is 65535.
public class CharCastLowerBound {
  char unknown(int i) {
    return (char) i;
  }

  char negativeRange(@IntRange(from = -50, to = 50) int i) {
    return (char) i;
  }

  Character boxed(int i) {
    return (Character) (char) i;
  }

  Character intersection(Object o) {
    return (Character & Comparable<Character>) o;
  }

  char positive(int i) {
    // :: warning: (cast.unsafe)
    return (@Positive char) i;
  }
}
