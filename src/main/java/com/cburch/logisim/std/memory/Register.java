/*
 * Logisim-evolution - digital logic design tool and simulator
 * Copyright by the Logisim-evolution developers
 *
 * https://github.com/logisim-evolution/
 *
 * This is free software released under GNU GPLv3 license
 */

package com.cburch.logisim.std.memory;

import static com.cburch.logisim.std.Strings.S;

import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.circuit.appear.DynamicElement;
import com.cburch.logisim.circuit.appear.DynamicElementProvider;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Attributes;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.fpga.designrulecheck.CorrectLabel;
import com.cburch.logisim.fpga.designrulecheck.Netlist;
import com.cburch.logisim.fpga.designrulecheck.netlistComponent;
import com.cburch.logisim.gui.icons.FlipFlopIcon;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceFactory;
import com.cburch.logisim.instance.InstancePainter;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.Port;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.tools.key.BitWidthConfigurator;
import com.cburch.logisim.tools.key.DirectionConfigurator;
import com.cburch.logisim.tools.key.JoinedConfigurator;
import com.cburch.logisim.util.GraphicsUtil;
import com.cburch.logisim.util.StringUtil;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.event.KeyEvent;
import java.util.Locale;

public class Register extends InstanceFactory implements DynamicElementProvider {
  /**
   * Unique identifier of the tool, used as reference in project files. Do NOT change as it will
   * prevent project files from loading.
   *
   * <p>Identifier value must MUST be unique string among all tools.
   */
  public static final String _ID = "Register";

  public static void drawRegisterClassic(
      InstancePainter painter,
      int x,
      int y,
      int nr_of_bits,
      boolean isLatch,
      boolean neg_active,
      boolean has_we,
      String value) {}

  public static void drawRegisterEvolution(
      InstancePainter painter,
      int x,
      int y,
      int nrOfBits,
      boolean isLatch,
      boolean negActive,
      boolean hasWE,
      Value value) {
    final var g = painter.getGraphics().create();
    try {
      final var outline = new Color(AppPreferences.COMPONENT_COLOR.get());
      final boolean dark = painter.useDarkBody();
      final var lead = dark ? new Color(0x259a9a) : outline;
      final var text = dark ? new Color(AppPreferences.COMPONENT_SECONDARY_COLOR.get()) : Color.BLACK;
      final var font = g.getFont();
      final boolean bus = nrOfBits > 1;

      if (dark) {
        g.setColor(AppPreferences.DARK_BODY_FILL);
        g.fillRect(x + 10, y + 20, 40, 60);
      }
      // Keep the original component body and all electrical anchors.
      g.setColor(outline);
      GraphicsUtil.switchToWidth(g, 1);
      g.drawRect(x + 10, y + 20, 40, 60);

      g.setColor(bus ? Value.multiColor : lead);
      Wire.useRenderStroke(g, bus, false);
      g.drawLine(x, y + 30, x + 10, y + 30);
      g.drawLine(x + 50, y + 30, x + 60, y + 30);

      g.setColor(lead);
      Wire.useRenderStroke(g, false, false);
      g.drawLine(x + 30, y + 80, x + 30, y + 90);
      if (hasWE) g.drawLine(x, y + 50, x + 10, y + 50);
      if (!negActive) {
        g.drawLine(x, y + 70, x + 10, y + 70);
      } else {
        g.drawLine(x, y + 70, x + 6, y + 70);
        g.setColor(outline);
        GraphicsUtil.switchToWidth(g, 1);
        g.drawOval(x + 6, y + 68, 4, 4);
      }

      g.setColor(text);
      g.setFont(font.deriveFont(7.0f));
      GraphicsUtil.drawText(g, "D", x + 14, y + 30,
          GraphicsUtil.H_LEFT, GraphicsUtil.V_CENTER);
      GraphicsUtil.drawText(g, "Q", x + 46, y + 30,
          GraphicsUtil.H_RIGHT, GraphicsUtil.V_CENTER);
      GraphicsUtil.drawCenteredText(g, "R", x + 30, y + 74);
      if (hasWE) {
        GraphicsUtil.drawText(g, "WE", x + 14, y + 50,
            GraphicsUtil.H_LEFT, GraphicsUtil.V_CENTER);
      }
      if (!isLatch) {
        g.setColor(outline);
        GraphicsUtil.switchToWidth(g, 1);
        g.drawPolyline(new int[] {x + 10, x + 16, x + 10},
            new int[] {y + 66, y + 70, y + 74}, 3);
      } else {
        g.setColor(text);
        GraphicsUtil.drawText(g, "E", x + 14, y + 70,
            GraphicsUtil.H_LEFT, GraphicsUtil.V_CENTER);
      }

      // Display the current value inside the symbol, without a filled badge.
      g.setColor(text);
      if (painter.getShowState() && value != null) {
        final int digits = (nrOfBits + 3) / 4;
        final String str = value.isFullyDefined()
            ? StringUtil.toHexString(nrOfBits, value.toLongValue())
            : "?".repeat(digits);
        if (!value.isFullyDefined()) g.setColor(value.getColor());
        g.setFont(font.deriveFont(str.length() > 6 ? 6.0f : 8.0f));
        final int rows = Math.max(1, (str.length() + 7) / 8);
        for (int row = 0; row < rows; row++) {
          final int start = row * 8;
          final int end = Math.min(start + 8, str.length());
          GraphicsUtil.drawCenteredText(g, str.substring(start, end),
              x + 30, y + 40 + row * 20);
        }
      } else {
        g.setFont(font.deriveFont(6.0f));
        GraphicsUtil.drawCenteredText(g, nrOfBits + " bit", x + 30, y + 40);
      }
    } finally {
      g.dispose();
    }
  }

  public void drawRegisterClassic(InstancePainter painter) {
    Graphics g = painter.getGraphics();
    Bounds bds = painter.getBounds();
    RegisterData state = (RegisterData) painter.getData();
    BitWidth widthVal = painter.getAttributeValue(StdAttr.WIDTH);
    int width = widthVal == null ? 8 : widthVal.getWidth();

    // determine text to draw in label
    String a;
    String b = null;
    if (painter.getShowState()) {
      long val = state == null ? 0 : state.value.toLongValue();
      final var str = StringUtil.toHexString(width, val);
      if (str.length() <= 4) {
        a = str;
      } else {
        int split = str.length() - 4;
        a = str.substring(0, split);
        b = str.substring(split);
      }
    } else {
      a = S.get("registerLabel");
      b = S.get("registerWidthLabel", "" + widthVal.getWidth());
    }

    // draw boundary, label
    painter.drawComponentBody();
    g.setColor(painter.getAttributeValue(StdAttr.LABEL_COLOR));
    painter.drawLabel();

    // draw input and output ports
    if (b == null) {
      painter.drawPort(IN, "D", Direction.EAST);
      painter.drawPort(OUT, "Q", Direction.WEST);
    } else {
      painter.drawPort(IN);
      painter.drawPort(OUT);
    }
    g.setColor(new Color(AppPreferences.COMPONENT_SECONDARY_COLOR.get()));
    painter.drawPort(CLR, "0", Direction.SOUTH);
    painter.drawPort(EN, S.get("memEnableLabel"), Direction.EAST);
    g.setColor(new Color(AppPreferences.COMPONENT_COLOR.get()));
    painter.drawClock(CK, Direction.NORTH);

    // draw contents
    if (painter.useDarkBody()) g.setColor(new Color(AppPreferences.COMPONENT_SECONDARY_COLOR.get()));
    if (b == null) {
      GraphicsUtil.drawText(
          g, a, bds.getX() + 15, bds.getY() + 4, GraphicsUtil.H_CENTER, GraphicsUtil.V_TOP);
    } else {
      GraphicsUtil.drawText(
          g, a, bds.getX() + 15, bds.getY() + 3, GraphicsUtil.H_CENTER, GraphicsUtil.V_TOP);
      GraphicsUtil.drawText(
          g, b, bds.getX() + 15, bds.getY() + 15, GraphicsUtil.H_CENTER, GraphicsUtil.V_TOP);
    }
  }

  static final int DELAY = 8;
  public static final int OUT = 0;
  public static final int IN = 1;
  public static final int CK = 2;
  public static final int CLR = 3;
  public static final int EN = 4;
  static final int Xsize = 60;
  static final int Ysize = 90;

  public static final Attribute<Boolean> ATTR_SHOW_IN_TAB =
      Attributes.forBoolean("showInTab", S.getter("registerShowInTab"));

  public static final Attribute<String> ATTR_LABEL_OFFSET = Attributes.forString(
      "labelOffset", new com.cburch.logisim.util.StringGetter() {
        @Override
        public String toString() {
          return "zh".equals(com.cburch.logisim.util.LocaleManager.getLocale().getLanguage())
              ? "标签偏移（空白为自动）" : "Label offset (blank = automatic)";
        }
      });

  public Register() {
    super(_ID, S.getter("registerComponent"), new RegisterHdlGeneratorFactory());
    setAttributes(
        new Attribute[] {
          StdAttr.WIDTH,
          StdAttr.TRIGGER,
          StdAttr.LABEL,
          StdAttr.LABEL_LOC,
          ATTR_LABEL_OFFSET,
          StdAttr.LABEL_FONT,
          ATTR_SHOW_IN_TAB,
          StdAttr.APPEARANCE
        },
        new Object[] {
          BitWidth.create(8),
          StdAttr.TRIG_RISING,
          "",
          Direction.NORTH,
          "",
          StdAttr.DEFAULT_LABEL_FONT,
          false,
          AppPreferences.getDefaultAppearance()
        });
    setKeyConfigurator(
        JoinedConfigurator.create(
            new BitWidthConfigurator(StdAttr.WIDTH),
            new DirectionConfigurator(StdAttr.LABEL_LOC, KeyEvent.ALT_DOWN_MASK)));
    setIcon(new FlipFlopIcon(FlipFlopIcon.REGISTER));
    setInstancePoker(RegisterPoker.class);
    setInstanceLogger(RegisterLogger.class);
  }

  @Override
  public Bounds getOffsetBounds(AttributeSet attrs) {
    if (attrs.getValue(StdAttr.APPEARANCE) == StdAttr.APPEAR_CLASSIC) {
      return Bounds.create(-30, -20, 30, 40);
    } else {
      return Bounds.create(0, 0, Xsize, Ysize);
    }
  }

  @Override
  protected void configureNewInstance(Instance instance) {
    instance.addAttributeListener();
    updatePorts(instance);
    updateLabelPosition(instance);
  }

  private void updateLabelPosition(Instance instance) {
    final var offset = instance.getAttributeValue(ATTR_LABEL_OFFSET);
    if (offset != null && !offset.isBlank()) {
      try {
        final var delta = Location.parse(offset);
        final var origin = instance.getLocation();
        instance.setTextField(StdAttr.LABEL, StdAttr.LABEL_FONT,
            origin.getX() + delta.getX(), origin.getY() + delta.getY(),
            GraphicsUtil.H_CENTER, GraphicsUtil.V_CENTER_OVERALL);
        return;
      } catch (IllegalArgumentException ignored) {
        // Invalid manually entered offsets fall back to the standard position.
      }
    }
    instance.computeLabelTextField(Instance.AVOID_SIDES);
  }

  private void updatePorts(Instance instance) {
    final var ps = new Port[5];
    if (instance.getAttributeValue(StdAttr.APPEARANCE) == StdAttr.APPEAR_CLASSIC) {
      ps[OUT] = new Port(0, 0, Port.OUTPUT, StdAttr.WIDTH);
      ps[IN] = new Port(-30, 0, Port.INPUT, StdAttr.WIDTH);
      ps[CK] = new Port(-20, 20, Port.INPUT, 1);
      ps[CLR] = new Port(-10, 20, Port.INPUT, 1);
      ps[EN] = new Port(-30, 10, Port.INPUT, 1);
    } else {
      ps[OUT] = new Port(60, 30, Port.OUTPUT, StdAttr.WIDTH);
      ps[IN] = new Port(0, 30, Port.INPUT, StdAttr.WIDTH);
      ps[CK] = new Port(0, 70, Port.INPUT, 1);
      ps[CLR] = new Port(30, 90, Port.INPUT, 1);
      ps[EN] = new Port(0, 50, Port.INPUT, 1);
    }
    ps[OUT].setToolTip(S.getter("registerQTip"));
    ps[IN].setToolTip(S.getter("registerDTip"));
    ps[CK].setToolTip(S.getter("registerClkTip"));
    ps[CLR].setToolTip(S.getter("registerClrTip"));
    ps[EN].setToolTip(S.getter("registerEnableTip"));
    instance.setPorts(ps);
  }

  @Override
  public String getHDLName(AttributeSet attrs) {
    final var CompleteName = new StringBuilder();
    CompleteName.append(CorrectLabel.getCorrectLabel(this.getName()).toUpperCase(Locale.ROOT));
    if ((attrs.getValue(StdAttr.TRIGGER) == StdAttr.TRIG_FALLING)
        || (attrs.getValue(StdAttr.TRIGGER) == StdAttr.TRIG_RISING)) {
      CompleteName.append("_FLIP_FLOP");
    } else {
      CompleteName.append("_LATCH");
    }
    return CompleteName.toString();
  }

  @Override
  public void paintInstance(InstancePainter painter) {
    if (painter.getAttributeValue(StdAttr.APPEARANCE) == StdAttr.APPEAR_CLASSIC) {
      drawRegisterClassic(painter);
    } else {
      final var state = (RegisterData) painter.getData();
      final var widthVal = painter.getAttributeValue(StdAttr.WIDTH);
      final var width = widthVal == null ? 8 : widthVal.getWidth();
      final var loc = painter.getLocation();
      int x = loc.getX();
      int y = loc.getY();

      // determine text to draw in label
      Object Trigger = painter.getAttributeValue(StdAttr.TRIGGER);
      final var IsLatch = Trigger.equals(StdAttr.TRIG_HIGH) || Trigger.equals(StdAttr.TRIG_LOW);
      final var NegActive =
          Trigger.equals(StdAttr.TRIG_FALLING) || Trigger.equals(StdAttr.TRIG_LOW);

      drawRegisterEvolution(
          painter, x, y, width, IsLatch, NegActive, true, (state == null) ? null : state.value);
      painter.drawLabel();

      // draw input and output ports
      painter.drawPort(IN);
      painter.drawPort(OUT);
      painter.drawPort(CLR);
      painter.drawPort(EN);
      painter.drawPort(CK);
    }
  }

  @Override
  public void propagate(InstanceState state) {
    final var dataWidth = state.getAttributeValue(StdAttr.WIDTH);
    Object triggerType = state.getAttributeValue(StdAttr.TRIGGER);
    var data = (RegisterData) state.getData();

    if (data == null) {
      data = new RegisterData(dataWidth);
      state.setData(data);
    }
    data.resize(dataWidth);

    final var triggered = data.updateClock(state.getPortValue(CK), triggerType);

    if (state.getPortValue(CLR) == Value.TRUE) {
      data.value = Value.createKnown(dataWidth, 0);
    } else if (triggered && state.getPortValue(EN) != Value.FALSE) {
      data.value = state.getPortValue(IN);
    }

    state.setPort(OUT, data.value, DELAY);
  }

  @Override
  public boolean checkForGatedClocks(netlistComponent comp) {
    return Netlist.isFlipFlop(comp.getComponent().getAttributeSet());
  }

  @Override
  public int[] clockPinIndex(netlistComponent comp) {
    return new int[] {CK};
  }

  @Override
  protected void instanceAttributeChanged(Instance instance, Attribute<?> attr) {
    if (attr == StdAttr.WIDTH || attr == StdAttr.APPEARANCE) {
      instance.recomputeBounds();
      updatePorts(instance);
      updateLabelPosition(instance);
    } else if (attr == StdAttr.LABEL_LOC || attr == ATTR_LABEL_OFFSET) {
      updateLabelPosition(instance);
    }
  }

  @Override
  public DynamicElement createDynamicElement(int x, int y, DynamicElement.Path path) {
    return new RegisterShape(x, y, path);
  }
}
