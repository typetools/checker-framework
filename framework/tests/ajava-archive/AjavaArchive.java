package ajavatestarchive;

import org.checkerframework.framework.testchecker.util.Odd;

// The ajava file for this class, which is read from an archive, writes `@Odd` on the return type
// and formal parameter of method `id` in an anonymous class.  Only tree-aware parsing of the ajava
// file for the compilation unit being checked reads annotations within an anonymous class, so the
// assignment in `check` type-checks only if that parsing reads the archive entry.
//
// The ajava file also writes `@Odd` on the return types of methods `toOdd` and `anonToOdd`, but
// not on their formal parameters.  Each `return` statement is an error only if the return type
// of the method declaration, as seen when checking the method body, includes the archived
// annotation.

public class AjavaArchive {
  void use(@Odd String p) {
    Object o =
        new Object() {
          String id(String s) {
            return s;
          }

          void check() {
            @Odd String x = id(p);
          }

          String anonToOdd(String s) {
            // :: error: (return)
            return s;
          }
        };
  }

  String toOdd(String s) {
    // :: error: (return)
    return s;
  }
}
