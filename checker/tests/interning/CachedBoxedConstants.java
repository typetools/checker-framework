import org.checkerframework.checker.interning.qual.Interned;
import org.checkerframework.checker.interning.qual.UnknownInterned;
import org.checkerframework.checker.nullness.qual.NonNull;

// Every boxing conversion of a constant from -128 to 127, or of a char constant from '\u0000' to
// '\u007f', yields the same object (JLS 5.1.7).
public class CachedBoxedConstants {
  static final int CACHED = 127;
  static final int UNCACHED = 128;

  void autoboxing() {
    @Interned Integer i1 = 5;
    @Interned Integer i2 = -128;
    @Interned Integer i3 = 127;
    @Interned Integer i4 = CACHED;
    @Interned Integer i5 = 100 + 27;
    // :: error: [assignment]
    @Interned Integer i6 = 128;
    // :: error: [assignment]
    @Interned Integer i7 = -129;
    // :: error: [assignment]
    @Interned Integer i8 = UNCACHED;

    @Interned Short s1 = 127;
    // :: error: [assignment]
    @Interned Short s2 = 128;

    @Interned Long l1 = -128L;
    // :: error: [assignment]
    @Interned Long l2 = 128L;

    @Interned Character c1 = '\u007f';
    // :: error: [assignment]
    @Interned Character c2 = '\u0080';

    @Interned Object o1 = 5;
    // :: error: [assignment]
    @Interned Object o2 = 1000;
    // :: error: [assignment]
    @Interned Double d = 1.0;
  }

  void nonConstant(int i) {
    // :: error: [assignment]
    @Interned Integer boxed = i;
  }

  void libraryValueOf(int i) {
    @Interned Integer i1 = Integer.valueOf(5);
    @Interned Short s1 = Short.valueOf((short) 5);
    @Interned Long l1 = Long.valueOf(5);
    @Interned Character c1 = Character.valueOf('a');
    // :: error: [assignment]
    @Interned Integer i2 = Integer.valueOf(1000);
    // :: error: [assignment]
    @Interned Integer i3 = Integer.valueOf(i);
    // :: error: [assignment]
    @Interned Integer i4 = Integer.valueOf("5");
  }

  // `Boolean.valueOf` and `Byte.valueOf` return a cached object for every value.
  void libraryValueOfEveryValueCached(boolean flag, byte b) {
    @Interned Boolean b1 = Boolean.valueOf(flag);
    @Interned Byte b2 = Byte.valueOf(b);
  }

  // A method that is not a boxed primitive's valueOf method might not return a cached object.
  static Integer valueOf(int x) {
    return x == 5 ? Integer.valueOf(1000 + x) : Integer.valueOf(x);
  }

  void userDefinedValueOf() {
    // :: error: [assignment]
    @Interned Integer i1 = valueOf(5);
    // :: error: [assignment]
    @Interned Integer i2 = CachedBoxedConstants.valueOf(5);
  }

  void cast(int i) {
    @Interned Integer i1 = (Integer) 5;
    @Interned Object o1 = (Object) 5;
    @Interned Character c1 = (Character) 'a';
    // :: error: [assignment]
    @Interned Integer i2 = (Integer) 1000;
    // :: error: [assignment]
    @Interned Integer i3 = (Integer) i;
    // An annotation of another type system does not prevent the inference.
    @Interned Integer i4 = (@NonNull Integer) 5;
    // :: error: [assignment]
    @Interned Integer i5 = (@NonNull Integer) 1000;
    // :: error: [assignment]
    @Interned Integer i6 = (@UnknownInterned Integer) 5;
  }

  void array(int i, Integer interned) {
    @Interned Integer[] a1 = new Integer[] {5, 127};
    @Interned Integer[] a2 = {5, -128};
    @Interned Object[] a3 = new Object[] {5, 'a'};
    @Interned Byte[] a4 = new Byte[] {1, 2};
    // :: error: [assignment]
    @Interned Integer[] a5 = new Integer[] {5, 1000};
    // :: error: [assignment]
    @Interned Integer[] a6 = new Integer[] {5, i};
    // :: error: [assignment]
    @Interned Integer[] a7 = new Integer[] {5, interned};
    // An annotation of another type system does not prevent the inference.
    @Interned Integer[] a8 = new @NonNull Integer[] {5, 127};
    // :: error: [assignment]
    @Interned Integer[] a9 = new @NonNull Integer[] {5, 1000};
    // :: error: [assignment]
    @Interned Integer[] a10 = new @UnknownInterned Integer[] {5, 127};
  }

  void dataflow() {
    Integer cached = 5;
    @Interned Object o1 = cached;
    Integer uncached = 1000;
    // :: error: [assignment]
    @Interned Object o2 = uncached;
    // The constant is narrowed before it is boxed.
    Short cachedShort = 5;
    @Interned Object o3 = cachedShort;
    Short uncachedShort = 1000;
    // :: error: [assignment]
    @Interned Object o4 = uncachedShort;
    cached = 1000;
    // :: error: [assignment]
    @Interned Object o5 = cached;
  }

  void dataflowNonConstant(int i) {
    Integer boxed = i;
    // :: error: [assignment]
    @Interned Object o = boxed;
  }

  void argument() {
    takesInterned(5);
    // :: error: [argument]
    takesInterned(1000);
  }

  @Interned Integer returned() {
    return 5;
  }

  void takesInterned(@Interned Integer i) {}

  <T extends @Interned Object> void consume(T x) {}

  void inference(boolean flag) {
    consume(5);
    consume(Integer.valueOf(5));
    consume(true);
    consume(flag);
    // :: error: [type.arguments.not.inferred]
    consume(1000);
  }
}
