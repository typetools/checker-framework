// Test input for ResourceLeakCountMustCallTest.

import java.io.FileInputStream;
import java.io.IOException;

class SkipUses {
  void leak(String name) throws IOException {
    // The test passes -AskipUses=java.io.FileInputStream, so the Resource Leak Checker reports no
    // error here.
    FileInputStream s = new FileInputStream(name);
  }
}
