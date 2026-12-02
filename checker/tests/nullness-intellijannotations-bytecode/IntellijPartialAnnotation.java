// Tests that an annotations.xml item that annotates only a parameter of a method in unchecked
// bytecode leaves the conservative default on the method's return type.

import org.apache.commons.io.FilenameUtils;

public class IntellijPartialAnnotation {

  // The annotations.xml file makes the parameter @Nullable, so passing null is permitted by the
  // Nullness Checker.  The file does not annotate the return type, which is conservatively
  // @Nullable.  The "argument" error is from the KeyFor Checker, whose conservative default for a
  // parameter in unchecked bytecode is @KeyForBottom.
  int extensionLength() {
    // :: error: [argument] :: error: [dereference.of.nullable]
    return FilenameUtils.getExtension(null).length();
  }
}
