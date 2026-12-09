package tw.ai_lab.screenshotbatch;

/**
 * 橫幅模組規格（純 Java）。與主題色模組互不 import。
 *
 * <ul>
 *   <li>開關：modules.banner（預設 off），只在打包時決定，司機關不掉。</li>
 *   <li>位置：外層捲動最上方，只會讓頁面變長；預覽高度公式與 280dp 清單不變。</li>
 *   <li>尺寸：滿版寬（內容寬）× 固定 120dp；centerCrop 不變形。點了不開任何網址。</li>
 *   <li>缺圖：當成關閉，不佔任何空間。</li>
 * </ul>
 */
final class BannerSpec {
    static final int HEIGHT_DP = 120;
    static final int GAP_BELOW_DP = 10;
    /** 素材放在 module-banner/assets/banner/banner.png，打包時才併進 APK。 */
    static final String ASSET_PATH = "banner/banner.png";
    /** 建議素材比例 3:1（例如 1080×360）；重要內容放中間安全區，左右可能被裁。 */
    static final int SUGGESTED_WIDTH_PX = 1080;
    static final int SUGGESTED_HEIGHT_PX = 360;

    private BannerSpec() { }

    /** 開關打開且真的有圖才顯示。 */
    static boolean shouldShow(boolean buildFlag, boolean assetPresent) {
        return buildFlag && assetPresent;
    }

    /** 解碼縮小倍率：圖不需要比畫面寬，避免大圖吃記憶體。 */
    static int sampleSize(int imageWidth, int imageHeight, int targetWidth, int targetHeight) {
        int sample = 1;
        if (imageWidth <= 0 || imageHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return 1;
        while (imageWidth / (sample * 2) >= targetWidth && imageHeight / (sample * 2) >= targetHeight) sample *= 2;
        return sample;
    }
}
