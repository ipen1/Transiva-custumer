package com.transiva.app;
import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;
public class CustomerThemeColorsTest {
 @Test public void bodyTextHasReadableContrastAcrossDarkAndSemanticPanels(){
  int[] backgrounds={CustomerThemeColors.PAGE,CustomerThemeColors.CARD,CustomerThemeColors.SOFT,0xff3c2d19,0xff12382f,0xff40232d};
  Random random=new Random(265);
  for(int bg:backgrounds)for(int i=0;i<1000;i++){
   int original=0xff000000|random.nextInt(0xffffff);
   int mapped=CustomerThemeColors.text(original,bg);
   assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.composite(mapped,bg),bg)>=4.5);
  }
 }
 @Test public void semanticBadgeColorsRemainRecognizable(){
  int bg=CustomerThemeColors.surface(0xfffff4d6,5);int fg=CustomerThemeColors.text(0xff8a5a00,bg);
  assertEquals(0xff3c2d19,bg);assertTrue(CustomerThemeColors.g(fg)>CustomerThemeColors.b(fg));
  assertEquals(0xff12382f,CustomerThemeColors.surface(0xffe7fff2,5));
  assertEquals(0xff40232d,CustomerThemeColors.surface(0xfffff1f2,5));
 }
 @Test public void blueBrandSurfacesSupportWhiteLabels(){
  for(int original:new int[]{0xff0b7cff,0xff25a7ff,0xff006bef,0xff2e9bff})
   assertTrue(CustomerThemeColors.contrast(0xffffffff,CustomerThemeColors.brand(original))>=4.5);
 }
 @Test public void transparentLayersAndExistingDarkSurfacesArePreserved(){
  assertEquals(0x20ffffff,CustomerThemeColors.surface(0x20ffffff,3));
  assertEquals(CustomerThemeColors.CARD,CustomerThemeColors.surface(CustomerThemeColors.CARD,4));
  assertEquals(0xff000000,CustomerThemeColors.composite(0x00ffffff,0xff000000));
 }
 @Test public void lightPaletteKeepsWhiteCardsAndSemanticBrandColors(){
  assertEquals(CustomerThemeColors.LIGHT_PAGE,CustomerThemeColors.lightSurface(0xfff5f8fd,1));
  assertEquals(CustomerThemeColors.LIGHT_SOFT,CustomerThemeColors.lightSurface(0xfff2f8ff,5));
  for(int c:new int[]{0xffffffff,0xff0b7cff,0xffeafbf2,0xfffff4d6,0xfffff1f2,0x20ffffff})assertEquals(c,CustomerThemeColors.lightSurface(c,3));
 }
 @Test public void lightTextStrengthensNeutralAndBlueWithoutChangingSemanticColors(){
  for(int bg:new int[]{CustomerThemeColors.LIGHT_PAGE,CustomerThemeColors.LIGHT_SOFT,0xffffffff}){
   for(int fg:new int[]{0xff64748b,0xff718096,0xff0b7cff,0xff0b3a78})
    assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.lightText(fg,bg),bg)>=4.5);
  }
  assertEquals(0xff07864b,CustomerThemeColors.lightText(0xff07864b,0xffffffff));
  assertEquals(0xffb91c1c,CustomerThemeColors.lightText(0xffb91c1c,0xffffffff));
  assertEquals(0x80718096,CustomerThemeColors.lightText(0x80718096,0xffffffff));
 }
 @Test public void bookingAddressForegroundStaysReadableAndRestoresInLightMode(){
  int[] addresses={0xff173153,0xff213953};
  int[] darkCards={CustomerThemeColors.CARD,0xff40232d,0xff3c2d19,0xff12382f};
  for(int address:addresses)for(int card:darkCards){
   int night=CustomerThemeColors.foreground(address,card,true);
   assertNotEquals(address,night);
   assertTrue(CustomerThemeColors.contrast(night,card)>=4.5);
   assertEquals(address,CustomerThemeColors.foreground(address,0xffffffff,false));
  }
 }
 @Test public void textKeepsContrastOnTintedLightCardsAndEmbeddedDarkPanels(){
  int[] tints={0xfffff4d6,0xffe7fff2,0xfffff1f2,0xfff1f5ff};
  for(int tint:tints)for(int semantic:new int[]{0xff5db68e,0xffe87163,0xffe6a845,0xff6ba7ff}){
   assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.foreground(semantic,tint,false),tint)>=4.5);
  }
  int darkPanel=0xff40232d;
  assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.foreground(0xff173153,darkPanel,false),darkPanel)>=4.5);
  assertEquals(0x00173153,CustomerThemeColors.foreground(0x00173153,darkPanel,true));
 }
 @Test public void actionLabelsUsePearlOnBlueAndNavyOnLightCards(){
  for(int brand:new int[]{0xff0b7cff,0xff075ef4,0xff22a4ff,0xff2e9bff,0xff105ac0}){
   int background=CustomerThemeColors.lightBlue(brand);
   assertEquals(CustomerThemeColors.PEARL,CustomerThemeColors.actionForeground(0xff000000,background,false));
   assertEquals(CustomerThemeColors.PEARL,CustomerThemeColors.foreground(0xff000000,background,true));
   assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.PEARL,background)>=4.5);
  }
  for(int background:new int[]{0xffffffff,CustomerThemeColors.LIGHT_PAGE,CustomerThemeColors.LIGHT_SOFT}){
   assertEquals(CustomerThemeColors.INK,CustomerThemeColors.actionForeground(0xffe0edff,background,false));
   assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.INK,background)>=4.5);
  }
 }
 @Test public void currencyUsesSurfaceContrastWithoutLosingGoldInDarkMode(){
  int wallet=0xff0b418c;
  assertEquals(CustomerThemeColors.PEARL,CustomerThemeColors.amountInk(wallet));
  assertEquals(CustomerThemeColors.INK,CustomerThemeColors.amountInk(0xffffffff));
  assertFalse(CustomerThemeColors.goldAmount(false,wallet));
  assertFalse(CustomerThemeColors.goldAmount(true,0xffffffff));
  assertTrue(CustomerThemeColors.goldAmount(true,wallet));
  assertTrue(CustomerThemeColors.goldAmount(true,CustomerThemeColors.CARD));
  assertEquals(CustomerThemeColors.AMOUNT_GOLD_BOTTOM,
    CustomerThemeColors.goldStop(CustomerThemeColors.AMOUNT_GOLD_BOTTOM,wallet));
  assertTrue(CustomerThemeColors.contrast(CustomerThemeColors.goldStop(
    CustomerThemeColors.AMOUNT_GOLD_BOTTOM,CustomerThemeColors.PRIMARY_BLUE),CustomerThemeColors.PRIMARY_BLUE)>=4.5);
 }
}
