import org.checkerframework.checker.interning.qual.Interned;

// The loop variable of an enhanced for loop that boxes each element of a primitive array is not
// interned, even though every primitive is.  The exceptions are boolean and byte, for which boxing
// returns a cached object.
public class EnhancedForBoxing {
  void boxInt(int[] ints) {
    for (Integer x : ints) {
      // :: error: [assignment]
      @Interned Integer y = x;
    }
    for (Object x : ints) {
      // :: error: [assignment]
      @Interned Object y = x;
    }
  }

  void boxBooleanAndByte(boolean[] bools, byte[] bytes) {
    for (Boolean x : bools) {
      @Interned Boolean y = x;
    }
    for (Byte x : bytes) {
      @Interned Byte y = x;
    }
  }
}
