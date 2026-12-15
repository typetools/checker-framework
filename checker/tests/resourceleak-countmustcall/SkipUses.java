// Test input for ResourceLeakCountMustCallTest.

import java.io.FileInputStream;
import java.io.IOException;

class SkipUses {
  void leak(String name) throws IOException {
    // The test passes -AskipUses=^SkipUses$, so the Resource Leak Checker does not report
    // required.method.not.called here.
    FileInputStream s = new FileInputStream(name);
  }
}
