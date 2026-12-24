/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.arith;

import static com.cburch.logisim.std.Strings.S;

import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.AttributeOption;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.gui.icons.ArithmeticIcon;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.tools.key.BitWidthConfigurator;

import java.awt.Color;
import java.awt.Graphics;
import java.math.BigInteger;

public class Multiplier extends InstanceFactory {
  /**
   * Unique identifier of the tool, used as reference in project files. Do NOT change as it will
   * prevent project files from loading.
   *
   * <p>Identifier value must MUST be unique string among all tools.
   */
  public static final String _ID = "Multiplier";

  public static final AttributeOption SIGNED_OPTION =
      new AttributeOption("twosComplement", "twosComplement", S.getter("twosComplementOption"));
  public static final AttributeOption SIGNED_UNSIGNED_OPTION =
      new AttributeOption("signedUnsigned", "signedUnsigned", S.getter("multiplierSignedUnsignedOption"));
  public static final AttributeOption UNSIGNED_OPTION =
      new AttributeOption("unsigned", "unsigned", S.getter("unsignedOption"));
  public static final Attribute<AttributeOption> MODE_ATTR =
      Attributes.forOption(
          "mode",
          S.getter("comparatorType"),
          new AttributeOption[] {SIGNED_OPTION, SIGNED_UNSIGNED_OPTION, UNSIGNED_OPTION});


  static Value[] computeProduct(BitWidth width, Value a, Value b, Value c_in, boolean unsignedA, boolean unsignedB) {
    int w = width.getWidth();
    if (c_in == Value.NIL || c_in.isUnknown()) c_in = Value.createKnown(width, 0);
    if (a.isFullyDefined() && b.isFullyDefined() && c_in.isFullyDefined()) {
      if (w <= 32) {
        long rr;
        var aa = unsignedA ? a.toLongValue() : a.toSignExtendedLongValue();
        var bb = unsignedB ? b.toLongValue() : b.toSignExtendedLongValue();
        var cc = unsignedA && unsignedB ? c_in.toLongValue() : c_in.toSignExtendedLongValue();
        rr = aa * bb + cc;
        return new Value[] {Value.createKnown(width, rr), Value.createKnown(width,  rr >> w)};
      }

      BigInteger aa = a.toBigInteger(unsignedA);
      BigInteger bb = b.toBigInteger(unsignedB);
      BigInteger cc = c_in.toBigInteger(unsignedA && unsignedB);
      BigInteger rr = aa.multiply(bb).add(cc);

      long lo = rr.longValue();
      long hi = rr.shiftRight(w).longValue();
      return new Value[] {Value.createKnown(width, lo), Value.createKnown(width, hi)};
    } else {
      Value[] avals = a.getAll();
      int aUnkIndex = findUnknown(avals);
      int aErrIndex = findError(avals);
      Value[] bvals = b.getAll();
      int bUnkIndex = findUnknown(bvals);
      int bErrorIndex = findError(bvals);
      Value[] cvals = c_in.getAll();
      int cUnkIndex = findUnknown(cvals);
      int cErrIndex = findError(cvals);

      int known = Math.min(Math.min(aUnkIndex, bUnkIndex), cUnkIndex);
      int error = Math.min(Math.min(aErrIndex, bErrorIndex), cErrIndex);

      BigInteger aa = a.toBigInteger(unsignedA);
      BigInteger bb = b.toBigInteger(unsignedB);
      BigInteger cc = c_in.toBigInteger(unsignedA && unsignedB);
      BigInteger rr = aa.multiply(bb).add(cc);
      long ret = rr.longValue();

      Value[] bits = new Value[w];
      for (int i = 0; i < w; i++) {
        if (i < known) {
          bits[i] = ((ret & (1 << i)) != 0 ? Value.TRUE : Value.FALSE);
        } else if (i < error) {
          bits[i] = Value.UNKNOWN;
        } else {
          bits[i] = Value.ERROR;
        }
      }
      return new Value[] {
        Value.create(bits), error < w ? Value.createError(width) : Value.createUnknown(width)
      };
    }
  }

  private static int findError(Value[] vals) {
    for (int i = 0; i < vals.length; i++) {
      if (vals[i].isErrorValue()) return i;
    }
    return vals.length;
  }

  private static int findUnknown(Value[] vals) {
    for (int i = 0; i < vals.length; i++) {
      if (!vals[i].isFullyDefined()) return i;
    }
    return vals.length;
  }

  static final int PER_DELAY = 1;
  public static final int IN0 = 0;
  public static final int IN1 = 1;
  public static final int OUT = 2;
  public static final int C_IN = 3;
  public static final int C_OUT = 4;

  public Multiplier() {
    super(_ID, S.getter("multiplierComponent"), new MultiplierHdlGeneratorFactory());
    setAttributes(
        new Attribute[] {StdAttr.WIDTH, Multiplier.MODE_ATTR, Adder.BODY_WIDTH, Adder.BODY_HEIGHT},
        new Object[] {BitWidth.create(8), Multiplier.UNSIGNED_OPTION, 2, 2});
    setKeyConfigurator(new BitWidthConfigurator(StdAttr.WIDTH));
    setIcon(new ArithmeticIcon("×"));

    setPorts(makePorts(40, 40));
  }

  private static int bodyWidth(AttributeSet attrs) {
    return attrs.getValue(Adder.BODY_WIDTH) * Adder.BODY_STEP;
  }

  private static int bodyHeight(AttributeSet attrs) {
    return attrs.getValue(Adder.BODY_HEIGHT) * Adder.BODY_STEP;
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrs) {
    final int w = bodyWidth(attrs), h = bodyHeight(attrs);
    return Bounds.create(-w, -h / 2, w, h);
  }

  private void updateGeometry(Instance instance) {
    final var attrs = instance.getAttributeSet();
    instance.recomputeBounds();
    instance.setPorts(makePorts(bodyWidth(attrs), bodyHeight(attrs)));
    instance.fireInvalidated();
  }

  private static Port[] makePorts(int w, int h) {
    Port[] ps = new Port[5];
    ps[IN0] = new Port(-w, -h / 2 + 10, Port.INPUT, StdAttr.WIDTH);
    ps[IN1] = new Port(-w, h / 2 - 10, Port.INPUT, StdAttr.WIDTH);
    ps[OUT] = new Port(0, 0, Port.OUTPUT, StdAttr.WIDTH);
    ps[C_IN] = new Port(-w / 2, -h / 2, Port.INPUT, StdAttr.WIDTH);
    ps[C_OUT] = new Port(-w / 2, h / 2, Port.OUTPUT, StdAttr.WIDTH);
    ps[IN0].setToolTip(S.getter("multiplierInputTip"));
    ps[IN1].setToolTip(S.getter("multiplierInputTip"));
    ps[OUT].setToolTip(S.getter("multiplierOutputTip"));
    ps[C_IN].setToolTip(S.getter("multiplierCarryInTip"));
    ps[C_OUT].setToolTip(S.getter("multiplierCarryOutTip"));
    return ps;
  }

  @Override
  protected void configureNewInstance(Instance instance) {
    instance.addAttributeListener();
    updateGeometry(instance);
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attr) {
    if (attr == Adder.BODY_WIDTH || attr == Adder.BODY_HEIGHT) updateGeometry(instance);
    else if (attr == Multiplier.MODE_ATTR) instance.fireInvalidated();
  }

  static void drawSignedOperation(Graphics g, int x, int y, int width, int height,
      boolean signedA, String operator, boolean signedB) {
    final var oldFont = g.getFont();
    final var font = oldFont.deriveFont(java.awt.Font.BOLD, (float) Math.min(14, height / 4));
    final var metrics = g.getFontMetrics(font);
    final String a = signedA ? "有" : "无";
    final String b = signedB ? "有" : "无";
    final String full = a + "符号" + operator + b + "符号";
    final int available = width - 8;
    final String label = metrics.stringWidth(full) <= available ? full : a + operator + b;
    final float scale = Math.min(1f, (float) available / metrics.stringWidth(label));
    g.setFont(font.deriveFont(font.getSize2D() * scale));
    final var fm = g.getFontMetrics();
    g.drawString(label, x - fm.stringWidth(label) / 2, y + (fm.getAscent() - fm.getDescent()) / 2);
    g.setFont(oldFont);
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    Graphics g = painter.getGraphics();
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    painter.drawBounds();
    g.setColor(new Color(AppPreferences.COMPONENT_SECONDARY_COLOR.get()));
    painter.drawPort(IN0);
    painter.drawPort(IN1);
    painter.drawPort(OUT);
    painter.drawPort(C_IN, "c in", Direction.NORTH);
    painter.drawPort(C_OUT, "c out", Direction.SOUTH);

    final Location loc = painter.getLocation();
    final int w = bodyWidth(painter.getAttributeSet());
    final int h = bodyHeight(painter.getAttributeSet());
    final var mode = painter.getAttributeValue(MODE_ATTR);
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    drawSignedOperation(g, loc.getX() - w / 2, loc.getY(), w, h,
        !UNSIGNED_OPTION.equals(mode), "×", SIGNED_OPTION.equals(mode));
  }

  @Override
  public void propagate(InstanceState state) {
    // get attributes
    BitWidth dataWidth = state.getAttributeValue(StdAttr.WIDTH);
    boolean unsignedA =
        state.getAttributeValue(Multiplier.MODE_ATTR).equals(Multiplier.UNSIGNED_OPTION);
    boolean unsignedB =
        !state.getAttributeValue(Multiplier.MODE_ATTR).equals(Multiplier.SIGNED_OPTION);

    // compute outputs
    Value a = state.getPortValue(IN0);
    Value b = state.getPortValue(IN1);
    Value c_in = state.getPortValue(C_IN);
    Value[] outs = computeProduct(dataWidth, a, b, c_in, unsignedA, unsignedB);

    // propagate them
    int delay = dataWidth.getWidth() * (dataWidth.getWidth() + 2) * PER_DELAY;
    state.setPort(OUT, outs[0], delay);
    state.setPort(C_OUT, outs[1], delay);
  }
}