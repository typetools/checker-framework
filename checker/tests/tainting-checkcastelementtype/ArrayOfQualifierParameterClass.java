import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;
import org.checkerframework.framework.qual.HasQualifierParameter;

// A cast from a non-array to an array checks only the class of the array, so it determines nothing
// about the qualifiers of the array's elements.  If the class of the elements has a qualifier
// parameter, their qualifier is invariant, so no element qualifier is safe.
public class ArrayOfQualifierParameterClass {

  @HasQualifierParameter(Tainted.class)
  static class Buffer {}

  // `o` can hold an `@Untainted Buffer[]`, which is not a `@Tainted Buffer[]`.
  void taintedElements(@Tainted Object o) {
    // :: warning: [cast.unsafe]
    @Tainted Buffer[] a = (@Tainted Buffer[]) o;
  }

  // `o` can hold a `@Tainted Buffer[]`, which is not an `@Untainted Buffer[]`.
  void untaintedElements(@Tainted Object o) {
    // :: warning: [cast.unsafe]
    @Untainted Buffer[] a = (@Untainted Buffer[]) o;
  }

  // Every use of Fixed is a subtype of its declaration bound `@Untainted`, the bottom qualifier.
  @Untainted @HasQualifierParameter(Tainted.class)
  static class Fixed {}

  // Every element of a Fixed[] is an `@Untainted Fixed`.
  void fixedElements(@Tainted Object o) {
    @Untainted Fixed[] a = (@Untainted Fixed[]) o;
  }

  // String has no qualifier parameter, and every String is a `@Tainted String`.
  void noQualifierParameter(@Tainted Object o) {
    @Tainted String[] a = (@Tainted String[]) o;
  }
}
