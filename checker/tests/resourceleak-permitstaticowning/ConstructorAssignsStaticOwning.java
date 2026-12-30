// Test that a constructor call discards refinements of a static owning field.  The
// -ApermitStaticOwning command-line option permits a constructor to assign the field.

import java.io.*;
import org.checkerframework.checker.calledmethods.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class ConstructorAssignsStaticOwning {

  static @Owning Writer out;

  ConstructorAssignsStaticOwning(File f) throws IOException {
    out = new FileWriter(f);
  }

  @EnsuresCalledMethods(value = "ConstructorAssignsStaticOwning.out", methods = "close")
  // :: error: [contracts.postcondition]
  static void test(File f) throws IOException {
    out.close();
    new ConstructorAssignsStaticOwning(f);
  }
}
