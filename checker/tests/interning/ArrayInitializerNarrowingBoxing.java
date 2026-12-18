import org.checkerframework.checker.interning.qual.Interned;

// A constant array initializer is narrowed to the component's primitive type before it is boxed.
public class ArrayInitializerNarrowingBoxing {
  void narrow() {
    var bs = new Byte[] {1, 2};
    @Interned Byte b = bs[0];
  }
}
