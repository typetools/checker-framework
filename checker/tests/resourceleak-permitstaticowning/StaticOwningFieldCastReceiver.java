// Test case for assigning a static owning field through a receiver that is a cast.  The receiver
// does not affect which field is assigned, so facts about `C.f` also hold for `((C) this).f`.

import java.io.IOException;
import java.io.InputStream;
import org.checkerframework.checker.mustcall.qual.Owning;

class StaticOwningFieldCastReceiver {

  private static @Owning InputStream is;

  void closeThenAssign() throws IOException {
    StaticOwningFieldCastReceiver.is.close();
    ((StaticOwningFieldCastReceiver) this).is = null;
  }

  void assignWithoutClosing() {
    // :: error: (required.method.not.called)
    ((StaticOwningFieldCastReceiver) this).is = null;
  }
}
