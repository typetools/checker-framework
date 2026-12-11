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
        // The checker treats the components of `a` and `c` as nullable, so it treats `a[1]` as
        // nullable.  `a` and `c` are the same array, so the assignment to `c[0]` stores a value
        // that the checker treats as nullable into `a[0]`.
        // :: error: [dereference.of.nullable]
        a[0].getMessage();
      }
    }
  }
}
