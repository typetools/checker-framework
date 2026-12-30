// Under -AskipUses=SkipMe, the Resource Leak Checker reports no diagnostic about a reassignment of
// an owning field that a class whose name matches SkipMe declares, even if the reassignment is in
// some other class.  It reports the same diagnostics as usual about a field of any other class.

import java.io.IOException;
import java.net.Socket;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.mustcall.qual.CreatesMustCallFor;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.Owning;

@InheritableMustCall("close")
class SkipMeReassignment {
  // Not private, so that CheckedReassignment can assign it.
  @Owning Socket s;

  {
    try {
      s = new Socket("localhost", 5);
    } catch (IOException e) {
    }
  }

  void reassignWithoutCreatesMustCallFor() throws IOException {
    s.close();
    s = new Socket();
  }

  @CreatesMustCallFor("#1")
  void reassignWithIncompatibleCreatesMustCallFor(SkipMeReassignment other) throws IOException {
    s.close();
    s = new Socket();
  }

  @EnsuresCalledMethods(value = "this.s", methods = "close")
  void close() throws IOException {
    s.close();
  }
}

@InheritableMustCall("close")
class CheckedReassignment {
  private @Owning Socket s;

  {
    try {
      // :: error: [required.method.not.called]
      s = new Socket("localhost", 5);
    } catch (IOException e) {
    }
  }

  // :: error: [missing.creates.mustcall.for]
  void reassignWithoutCreatesMustCallFor() throws IOException {
    s.close();
    s = new Socket();
  }

  @CreatesMustCallFor("#1")
  // :: error: [incompatible.creates.mustcall.for]
  void reassignWithIncompatibleCreatesMustCallFor(CheckedReassignment other) throws IOException {
    s.close();
    s = new Socket();
  }

  // Without -AskipUses, this method would have errors missing.creates.mustcall.for and
  // required.method.not.called.
  void reassignSkippedField(SkipMeReassignment other) throws IOException {
    other.s = new Socket();
  }

  @EnsuresCalledMethods(value = "this.s", methods = "close")
  void close() throws IOException {
    s.close();
  }
}
