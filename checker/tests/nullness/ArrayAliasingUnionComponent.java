import java.io.IOException;
import java.sql.SQLException;
import org.checkerframework.checker.nullness.qual.Nullable;

// javac infers an array whose component type is a union type for `pack(e, e)`, where `e` is a
// multi-catch exception parameter.  Two variables of that type can be the same array.
public class ArrayAliasingUnionComponent {

  @SafeVarargs
  static <T> @Nullable T[] pack(T... values) {
    return values;
  }

  static void throwSomething(boolean b) throws IOException, SQLException {
    if (b) {
      throw new IOException();
    } else {
      throw new SQLException();
    }
  }

  static void sameArray(boolean b) {
    try {
      throwSomething(b);
    } catch (IOException | SQLException e) {
      var a = pack(e, e);
      var c = a;
      if (a[0] != null) {
        c[0] = a[1];
        // The checker treats the components of `a` and `c` as nullable, so it does not know that
        // `a[1]` is non-null.  `a` and `c` are the same array, so the assignment to `c[0]` changes
        // `a[0]`, storing a value that the checker treats as nullable.
        // :: error: [dereference.of.nullable]
        a[0].getMessage();
      }
    }
  }

  static class Base extends Exception {
    @Nullable Object f;
  }

  static class E1 extends Base {}

  static class E2 extends Base {}

  static class E3 extends Base {}

  static void throwE1OrE2(boolean b) throws E1, E2 {
    if (b) {
      throw new E1();
    } else {
      throw new E2();
    }
  }

  // An element of an array whose component type is `E1 | E2` can be an `E3`, because the array is
  // a `Base[]` at run time.
  static void covariantStore(boolean b, E3 third) {
    try {
      throwE1OrE2(b);
    } catch (E1 | E2 e) {
      var a = pack(e);
      @Nullable Base[] wide = a;
      wide[0] = third;
      if (third.f != null && a[0] != null) {
        // `a[0]` and `third` are the same object, so this assignment sets `third.f` to null.
        a[0].f = null;
        // :: error: [dereference.of.nullable]
        third.f.toString();
      }
    }
  }
}
