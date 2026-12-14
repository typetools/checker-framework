import org.checkerframework.common.value.qual.IntVal;

// When an assignment narrows a constant and then boxes it, the "found" type in an error message is
// the narrowed, boxed type.
public class BoxingNarrowingFoundType {
  void assign() {
    @IntVal(2) Byte b = 1;
  }
}
