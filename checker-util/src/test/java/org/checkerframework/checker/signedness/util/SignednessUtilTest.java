package org.checkerframework.checker.signedness.util;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import org.junit.Assert;
import org.junit.Test;

public final class SignednessUtilTest {

  @Test
  public void test_charConversions() {
    char c = '\uABCD';

    Assert.assertEquals(0xABCDL, SignednessUtil.toUnsignedLong(c));
    Assert.assertEquals(0xABCD, SignednessUtil.toUnsignedInt(c));
    Assert.assertEquals((short) 0xABCD, SignednessUtil.toUnsignedShort(c));

    Assert.assertEquals(0xFFFF, SignednessUtil.toUnsignedInt('\uFFFF'));
    Assert.assertEquals(0x7F, SignednessUtil.toUnsignedInt('\u007F'));
  }

  @Test
  public void test_writeUnsignedChar() throws IOException {
    File file = File.createTempFile("SignednessUtilTest", ".bin");
    file.deleteOnExit();

    try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
      SignednessUtil.writeUnsignedChar(f, '\uABCD');
      f.seek(0);
      Assert.assertEquals('\uABCD', f.readChar());
    }
  }
}
