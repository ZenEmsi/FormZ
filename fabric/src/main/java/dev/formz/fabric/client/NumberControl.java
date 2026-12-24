package dev.formz.fabric.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.*;
import net.minecraft.network.chat.Component;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** A bounded slider with precise input and a reset button. */
final class NumberControl {
    private NumberControl() {}
    static void add(Consumer<AbstractWidget> widgets,Font font,int x,int y,int width,String label,
                    double initial,double min,double max,double step,double defaultValue,DoubleConsumer change) {
        int input=Math.min(56,Math.max(40,width/4)),reset=34,sliderWidth=width-input-reset-8;
        if(sliderWidth<30 || max<=min || step<=0) return;
        class Slider extends AbstractSliderButton {
            EditBox exact;
            boolean syncing;
            double actual;
            Slider() {super(x,y,sliderWidth,20,Component.empty(),(Math.max(min,Math.min(max,initial))-min)/(max-min));actual=Math.max(min,Math.min(max,initial));updateMessage();}
            double number() {
                return Math.max(min,Math.min(max,min+Math.round(value*(max-min)/step)*step));
            }
            String format(double n) {
                return step>=1?Long.toString(Math.round(n)):String.format(Locale.ROOT,"%.4f",n).replaceAll("0+$","").replaceAll("\\.$","");
            }
            @Override protected void updateMessage() {setMessage(Component.literal(label+" "+format(actual)));}
            @Override protected void applyValue() {
                if(syncing) return;
                double n=number();actual=n;change.accept(n);updateMessage();
                if(exact!=null && !syncing) {
                    syncing=true;try {exact.setValue(format(n));exact.setTextColor(0xFFFFFFFF);} finally {syncing=false;}
                }
            }
            void assign(double n) {
                setValue((Math.max(min,Math.min(max,n))-min)/(max-min));updateMessage();
                if(!syncing && exact!=null) {
                    syncing=true;try {exact.setValue(format(actual));exact.setTextColor(0xFFFFFFFF);} finally {syncing=false;}
                }
            }
            @Override public boolean keyPressed(net.minecraft.client.input.KeyEvent e) {
                if(isFocused() && (e.isLeft() || e.isRight())) {
                    assign(number()+(e.isLeft()?-step:step));return true;
                }
                return super.keyPressed(e);
            }
        }
        Slider slider=new Slider();
        slider.setTooltip(Tooltip.create(Component.literal(label+" · "+min+" to "+max+" · step "+step)));
        EditBox exact=new EditBox(font,x+sliderWidth+4,y,input,20,Component.literal(label+" exact value"));
        slider.exact=exact;exact.setValue(slider.format(slider.number()));
        exact.setResponder(s->{
            if(slider.syncing) return;
            try {
                double n=Double.parseDouble(s);
            if(Double.isFinite(n) && n>=min && n<=max && (step<1 || n==Math.rint(n))) {
                    exact.setTextColor(0xFFFFFFFF);
                    slider.syncing=true;
                    try {slider.assign(n);slider.actual=n;slider.updateMessage();} finally {slider.syncing=false;}
                    change.accept(n);
                } else exact.setTextColor(0xFFFF7777);
            } catch(NumberFormatException ignored) {exact.setTextColor(0xFFFF7777);}
        });
        widgets.accept(slider);widgets.accept(exact);
        widgets.accept(Button.builder(Component.literal("R"),b->slider.assign(defaultValue))
                .tooltip(Tooltip.create(Component.literal("Reset "+label))).bounds(x+sliderWidth+input+8,y,reset,20).build());
    }
}
