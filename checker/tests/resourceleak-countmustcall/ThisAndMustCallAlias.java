// Test input for ResourceLeakCountMustCallTest.

import java.io.FileInputStream;
import java.io.IOException;
import org.checkerframework.checker.mustcall.qual.InheritableMustCall;
import org.checkerframework.checker.mustcall.qual.MustCallAlias;
import org.checkerframework.common.returnsreceiver.qual.This;

class ThisAndMustCallAlias {
  @InheritableMustCall("close")
  static class Holder {
    // Each must-call-alias formal parameter is counted, though its declared type, Object, has no
    // must-call obligation.  It is not verified, because neither the constructor nor the method
    // stores or returns it.
    @SuppressWarnings("all") // this test is about the caller
    @MustCallAlias Holder(@MustCallAlias Object o) {}

    @SuppressWarnings("all") // this test is about the caller
    @MustCallAlias @This Holder add(@MustCallAlias Object o) {
      return this;
    }

    void close() {}
  }

  static void leak(String name1, String name2) throws IOException {
    FileInputStream f1 = new FileInputStream(name1);
    // h shares the obligation of f1.
    Holder h = new Holder(f1);
    FileInputStream f2 = new FileInputStream(name2);
    // The result is an alias of both h and f2.
    Holder result = h.add(f2);
    // These assignments remove f1, h, and f2 from the resource aliases of their Obligations, so
    // the two Obligations come to have the same resource aliases.
    f1 = null;
    h = null;
    f2 = null;
    // Both FileInputStreams leak, so neither is verified.
    result.toString();
  }
}
