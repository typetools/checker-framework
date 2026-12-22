// Test case for a postcondition about an alias whose declared type is wider than the type
// variable that is the type of its value.  The greatest lower bound of the postcondition's
// annotation and the unannotated type variable must not lose the accumulated facts.

import java.io.Closeable;
import java.io.IOException;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.*;

public class TypevarWidenedAlias {

  @EnsuresCalledMethods(value = "#1", methods = "close")
  static void closeIt(Closeable c) throws IOException {
    c.close();
  }

  static void doNothing(Closeable c) {}

  static <T extends Closeable> void widenedAlias(@Owning @MustCall("close") T t)
      throws IOException {
    Closeable alias = t;
    closeIt(alias);
  }

  // :: error: required.method.not.called
  static <T extends Closeable> void widenedAliasNotClosed(@Owning @MustCall("close") T t) {
    Closeable alias = t;
    doNothing(alias);
  }
}
