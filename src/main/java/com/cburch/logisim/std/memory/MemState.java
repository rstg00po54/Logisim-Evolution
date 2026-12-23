/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.memory;

import com.cburch.hex.HexModel;
import com.cburch.hex.HexModelListener;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.instance.InstanceData;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.StringUtil;
import java.awt.Color;
import java.awt.Graphics;

class MemState implements InstanceData, Cloneable, HexModelListener {

  private MemContents contents;
  private long curScroll = 0;
  private long cursorLoc = -1;
  private long curAddr = -1;
  private boolean recalculateParameters = true;
  private int nrOfLines = 1;
  private int nrDataSymbolsEachLine = 1;
  private int addrBlockSize = 0;
  private int dataBlockSize = 0;
  private int dataSize = 0;
  private int spaceSize = 0;
  private int xOffset = 0;
  private int yOffset = 0;
  private int charHeight = 0;
  private Bounds displayWindow;
  private int fixedColumns;
  private boolean byteAddresses;

  void setDisplay(int columns, boolean bytes) {
    if (fixedColumns != columns || byteAddresses != bytes) {
      fixedColumns = columns;
      byteAddresses = bytes;
      recalculateParameters = true;
    }
  }

  // A sub-byte or partial-byte word occupies a whole number of displayed bytes.
  int addressStride() {
    return byteAddresses ? (getDataBits() + 7) / 8 : 1;
  }

  String addressLabel(long word) {
    int bits = byteAddresses ? Math.max(32, getAddrBits()) : getAddrBits();
    return StringUtil.toHexString(bits, word * addressStride());
  }

  private int addressWidth(Graphics g) {
    final int width = g.getFontMetrics().stringWidth(addressLabel(0));
    return byteAddresses || fixedColumns > 0 ? width + 4 : ((width + 9) / 10) * 10;
  }

  private int columnsThatFit(int width, int addressWidth, int cellWidth) {
    if (fixedColumns > 0) return Math.min(fixedColumns, 1 << getAddrBits());
    int count = Math.max(1, (width - addressWidth) / cellWidth);
    return Math.min(1 << getAddrBits(), count > 3 ? count - count % 2 : count);
  }

  private void fitFont(Graphics g, int width, int height) {
    final var base = new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, g.getFont().getSize());
    final var digits = StringUtil.toHexString(getDataBits(), 0) + " ";
    final int count = Math.min(Math.max(1, fixedColumns), 1 << getAddrBits());
    final var metrics = g.getFontMetrics(base);
    final int needed = metrics.stringWidth(addressLabel(0)) + count * metrics.stringWidth(digits);
    final float scale = Math.min(1f, (width - 4f) / Math.max(1, needed));
    for (float size = Math.max(1f, base.getSize2D() * scale); ; size = Math.max(1f, size - 0.25f)) {
      g.setFont(base.deriveFont(size));
      final var fm = g.getFontMetrics();
      if (size <= 1 || (addressWidth(g) + count * fm.stringWidth(digits) <= width
          && fm.getHeight() + 2 <= height))
        break;
    }
  }


  MemState(MemContents contents) {
    this.contents = contents;
    setBits(contents.getLogLength(), contents.getWidth());
    contents.addHexModelListener(this);
  }

  @Override
  public void bytesChanged(HexModel source, long start, long numBytes, long[] oldValues) {}

  private void calculateDisplayParameters(
      Graphics g, int offsetX, int offsetY, int DisplayWidth, int DisplayHeight) {
    recalculateParameters = false;
    displayWindow = Bounds.create(offsetX, offsetY, DisplayWidth, DisplayHeight);
    final var addrBits = getAddrBits();
    final var dataBits = contents.getWidth();
    final var font = g.getFont();
    final var fm = g.getFontMetrics(font);
    addrBlockSize = addressWidth(g);
    dataSize = fm.stringWidth(StringUtil.toHexString(dataBits, 0) + " ");
    spaceSize = fm.stringWidth(" ");
    nrDataSymbolsEachLine = columnsThatFit(DisplayWidth, addrBlockSize, dataSize);
    nrOfLines =
        DisplayHeight
            / (fm.getHeight() + 2); // (dataBits == 1) ? 1 : TotalHeight / (fm.getHeight() + 2);
    if (nrOfLines == 0) nrOfLines = 1;
    var totalShowableEntries = nrDataSymbolsEachLine * nrOfLines;
    final var totalNrOfEntries = (1 << addrBits);
    while (totalShowableEntries > (totalNrOfEntries + nrDataSymbolsEachLine - 1)) {
      nrOfLines--;
      totalShowableEntries -= nrDataSymbolsEachLine;
    }
    if (nrOfLines == 0) {
      nrOfLines = 1;
      nrDataSymbolsEachLine = totalNrOfEntries;
    }
    /* here we calculate to total x-sizes */
    dataBlockSize = nrDataSymbolsEachLine * (dataSize);
    final var totalWidth = addrBlockSize + dataBlockSize;
    xOffset = offsetX + (DisplayWidth / 2) - (totalWidth / 2);
    /* Same calculations for the height */
    charHeight = fm.getHeight();
    yOffset = offsetY;
    setScroll(curScroll);
    if (isValidAddr(cursorLoc)) scrollToShow(cursorLoc);
    else if (isValidAddr(curAddr)) scrollToShow(curAddr);
  }

  @Override
  public MemState clone() {
    try {
      MemState ret = (MemState) super.clone();
      ret.contents = contents.clone();
      ret.contents.addHexModelListener(ret);
      return ret;
    } catch (CloneNotSupportedException e) {
      return null;
    }
  }

  //
  // methods for accessing data within memory
  //
  int getAddrBits() {
    return contents.getLogLength();
  }

  //
  // graphical methods
  //
  public long getAddressAt(int x, int y) {
    /*
     * This function returns the address of a data symbol inside the data
     * block
     */
    int ystart = yOffset;
    int ystop = ystart + nrOfLines * (charHeight + 2);
    int xstart = xOffset + addrBlockSize;
    int xstop = xstart + dataBlockSize;
    if ((x < xstart) | (x >= xstop) | (y < ystart) | (y >= ystop)) return -1;
    x = x - xstart;
    y = y - ystart;
    int line = y / (charHeight + 2);
    int symbol = x / (dataSize);
    long pointedAddr = curScroll + (line * nrDataSymbolsEachLine) + symbol;
    return isValidAddr(pointedAddr) ? pointedAddr : getLastAddress();
  }

  public Bounds getBounds(long addr, Bounds bds) {
    /* This function returns the rectangle shape around an item */
    if (addr >= 0) {
      addr -= curScroll;
    }
    return Bounds.create(bds.getX() + xOffset, bds.getY() + yOffset, addrBlockSize, charHeight + 2);
  }

  public Bounds getDataBounds(long addr, Bounds bds) {
    var curAddr = (int) curScroll;
    for (var row = 0; row < nrOfLines; row++) {
      for (var column = 0; column < nrDataSymbolsEachLine; column++) {
        if ((curAddr + column) == addr && isValidAddr(curAddr + column))
          return getDataBound(bds.getX(), bds.getY(), row, column);
      }
      curAddr += nrDataSymbolsEachLine;
    }
    return Bounds.EMPTY_BOUNDS;
  }

  public MemContents getContents() {
    return contents;
  }

  long getCurrent() {
    return curAddr;
  }

  //
  // methods for manipulating cursor and scroll location
  //
  long getCursor() {
    return cursorLoc;
  }

  int getDataBits() {
    return contents.getWidth();
  }

  long getLastAddress() {
    return (1L << contents.getLogLength()) - 1;
  }

  int getNrOfLineItems() {
    return nrDataSymbolsEachLine;
  }

  int getNrOfLines() {
    return nrOfLines;
  }

  long getScroll() {
    return curScroll;
  }

  public boolean isSplitted() {
    return false;
  }

  boolean isValidAddr(long addr) {
    int addrBits = contents.getLogLength();
    return addr >>> addrBits == 0;
  }

  @Override
  public void metainfoChanged(HexModel source) {
    setBits(contents.getLogLength(), contents.getWidth());
  }

  private boolean displayMetricsChanged(Graphics g) {
    final var fm = g.getFontMetrics(g.getFont());
    final var dataBits = contents.getWidth();
    return charHeight != fm.getHeight()
        || addrBlockSize != addressWidth(g)
        || dataSize != fm.stringWidth(StringUtil.toHexString(dataBits, 0) + " ")
        || spaceSize != fm.stringWidth(" ");
  }

  private boolean windowChanged(
      Graphics g, int offsetX, int offsetY, int displayWidth, int displayHeight) {
    return displayWindow.getX() != offsetX
        || displayWindow.getY() != offsetY
        || displayWindow.getWidth() != displayWidth
        || displayWindow.getHeight() != displayHeight
        || displayMetricsChanged(g);
  }

  public void paint(
      Graphics g,
      int leftX,
      int topY,
      int offsetX,
      int offsetY,
      int displayWidth,
      int displayHeight,
      int nrItemsToHighlight) {
    if (displayWidth <= 0 || displayHeight <= 0) return;
    final var grid = g.create();
    try {
      if (fixedColumns > 0 || byteAddresses) {
        if (grid instanceof java.awt.Graphics2D g2) {
          g2.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS,
              java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        }
        fitFont(grid, displayWidth, displayHeight);
      }
      paintGrid(grid, leftX, topY, offsetX, offsetY, displayWidth, displayHeight, nrItemsToHighlight);
    } finally {
      grid.dispose();
    }
  }

  private void paintGrid(Graphics g, int leftX, int topY, int offsetX, int offsetY,
      int displayWidth, int displayHeight, int nrItemsToHighlight) {
    if (recalculateParameters || windowChanged(g, offsetX, offsetY, displayWidth, displayHeight))
      calculateDisplayParameters(g, offsetX, offsetY, displayWidth, displayHeight);
    final var blockHeight = nrOfLines * (charHeight + 2);
    final var totalNrOfEntries = (1 << getAddrBits());
    // Match the schematic canvas rather than the native window theme.
    // This also preserves the light palette when print-view colors are active.
    final var canvasColor = new Color(AppPreferences.GRID_BG_COLOR.get());
    final boolean dark = 299 * canvasColor.getRed() + 587 * canvasColor.getGreen()
        + 114 * canvasColor.getBlue() < 128000;
    final var panelColor = dark ? new Color(0x101617) : Color.LIGHT_GRAY;
    final var addressBackground = dark ? new Color(0x152122) : panelColor;
    final var dividerColor = dark ? new Color(0x344b4c) : Color.DARK_GRAY;
    final var dataColor = dark ? new Color(0xdadfda) : Color.BLACK;
    final var addressColor = dark ? new Color(0x83c6cb) : Color.BLACK;
    final var activeColor = dark ? new Color(0x185b56) : Color.DARK_GRAY;
    g.setColor(panelColor);
    g.fillRect(leftX + xOffset, topY + yOffset, dataBlockSize + addrBlockSize, blockHeight);
    if (dark) {
      g.setColor(addressBackground);
      g.fillRect(leftX + xOffset, topY + yOffset, addrBlockSize, blockHeight);
    }
    g.setColor(dividerColor);
    g.drawRect(leftX + xOffset + addrBlockSize, topY + yOffset, dataBlockSize, blockHeight);
    g.setColor(dataColor);
    /* draw the addresses */
    int addr = (int) curScroll;
    if ((addr + (nrOfLines * nrDataSymbolsEachLine)) > totalNrOfEntries) {
      addr = totalNrOfEntries - (nrOfLines * nrDataSymbolsEachLine);
      if (addr < 0) addr = 0;
      curScroll = addr;
    }
    /* draw the contents */
    int firsty = topY + getFirstYoffset();
    int yinc = getDataBlockHeight();
    int firstx = leftX + getFirstXoffset();
    for (var i = 0; i < nrOfLines; i++) {
      /* Draw address */
      g.setColor(addressColor);
      GraphicsUtil.drawText(
          g,
          addressLabel(addr),
          leftX + xOffset + (addrBlockSize / 2),
          firsty + i * (yinc),
          GraphicsUtil.H_CENTER,
          GraphicsUtil.V_CENTER);
      /* Draw data */
      g.setColor(dataColor);
      for (var j = 0; j < nrDataSymbolsEachLine; j++) {
        long value = contents.get(addr + j);
        if (isValidAddr(addr + j)) {

          if (highLight((addr + j), nrItemsToHighlight)) {
            final var dataBounds = getDataBound(leftX, topY, i, j);
            g.setColor(activeColor);
            g.fillRect(
                dataBounds.getX(),
                dataBounds.getY(),
                dataBounds.getWidth(),
                dataBounds.getHeight());
            g.setColor(Color.WHITE);
            GraphicsUtil.drawText(
                g,
                StringUtil.toHexString(contents.getWidth(), value),
                firstx + j * dataSize,
                firsty + i * yinc,
                GraphicsUtil.H_CENTER,
                GraphicsUtil.V_CENTER);
            g.setColor(dataColor);
          } else {
            GraphicsUtil.drawText(
                g,
                StringUtil.toHexString(contents.getWidth(), value),
                firstx + j * dataSize,
                firsty + i * yinc,
                GraphicsUtil.H_CENTER,
                GraphicsUtil.V_CENTER);
          }
        }
      }
      addr += nrDataSymbolsEachLine;
    }
  }

  private boolean highLight(int addr, int nrItemsToHighlight) {
    return (addr >= curAddr) && (addr < curAddr + nrItemsToHighlight);
  }

  private Bounds getDataBound(int xoff, int yoff, int line, int column) {
    return Bounds.create(
        xoff + getFirstXoffset() + column * dataSize - (dataSize / 2) - 1,
        yoff + getFirstYoffset() + line * getDataBlockHeight() - (charHeight / 2) - 1,
        getDataBlockWidth(),
        getDataBlockHeight());
  }

  private int getFirstXoffset() {
    return xOffset + addrBlockSize + (spaceSize / 2) + ((dataSize - spaceSize) / 2);
  }

  private int getFirstYoffset() {
    return yOffset + (charHeight / 2) + 1;
  }

  private int getDataBlockWidth() {
    return dataSize + 2;
  }

  private int getDataBlockHeight() {
    return charHeight + 2;
  }

  void scrollToShow(long addr) {
    if (recalculateParameters) return;
    int addrBits = contents.getLogLength();
    if ((addr >>> addrBits) != 0) return;
    if (addr < curScroll) {
      long linesToScroll = (curScroll - addr + nrDataSymbolsEachLine - 1) / nrDataSymbolsEachLine;
      curScroll -= linesToScroll * nrDataSymbolsEachLine;
    } else if (addr >= (curScroll + nrOfLines * nrDataSymbolsEachLine)) {
      long curScrollEnd = curScroll + nrOfLines * nrDataSymbolsEachLine - 1;
      long linesToScroll = (addr - curScrollEnd + nrDataSymbolsEachLine - 1) / nrDataSymbolsEachLine;
      curScroll += linesToScroll * nrDataSymbolsEachLine;
      long totalNrOfEntries = (1 << addrBits);
      if ((curScroll + (nrOfLines * nrDataSymbolsEachLine)) > totalNrOfEntries) {
        curScroll = totalNrOfEntries - (nrOfLines * nrDataSymbolsEachLine);
      }
    }
    if (curScroll < 0) curScroll = 0;
  }

  //
  // methods for accessing the address bits
  //
  private void setBits(int addrBits, int dataBits) {
    recalculateParameters = true;
    if (contents == null) {
      contents = MemContents.create(addrBits, dataBits, false);
    } else {
      contents.setDimensions(addrBits, dataBits);
    }
    cursorLoc = -1;
    curAddr = -1;
    curScroll = 0;
  }

  void setCurrent(long value) {
    curAddr = isValidAddr(value) ? value : -1L;
  }

  void setCursor(long value) {
    cursorLoc = isValidAddr(value) ? value : -1L;
  }

  void setScroll(long addr) {
    if (recalculateParameters) return;
    long maxAddr = (1 << getAddrBits()) - (nrOfLines * nrDataSymbolsEachLine);
    if (addr > maxAddr) {
      addr = maxAddr; // note: maxAddr could be negative
    }
    if (addr < 0) {
      addr = 0;
    }
    curScroll = fixedColumns > 0 ? addr - addr % nrDataSymbolsEachLine : addr;
  }
}
