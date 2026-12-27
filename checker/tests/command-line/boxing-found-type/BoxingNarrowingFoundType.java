import org.checkerframework.checker.interning.qual.Interned;

// When an assignment narrows a constant and then boxes it, the "found" type in an error message is
// the narrowed, boxed type.  A boxed short need not be interned.
public class BoxingNarrowingFoundType {
  void assign() {
    @Interned Short s = 1000;
  }
}
