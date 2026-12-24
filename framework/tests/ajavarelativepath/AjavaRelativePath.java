package tests.ajavarelativepath;

// AjavaRelativePathTest names the ajava file for this class by a relative path with no leading
// separator, "tests/ajavarelativepath/AjavaRelativePath-...ajava", which is exactly the path that
// this class's package and name determine.  The ajava file writes `@Odd` on the return type of
// method `anonToOdd` of an anonymous class.  Only the tree-aware parse of the ajava file for this
// compilation unit can annotate a member of an anonymous class, so the `return` statement is an
// error only if the checker finds the ajava file for this compilation unit.

public class AjavaRelativePath {
  Object anon() {
    return new Object() {
      String anonToOdd(String s) {
        // :: error: (return)
        return s;
      }
    };
  }
}
