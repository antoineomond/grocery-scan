# OCR
- [x] Extract the total price from the photo of a receipt. For now, assume that the prices printed on the receipt are either in EUR if the receipt is printed in French or in NOK if the receipt is printed in Norwegian.
- [x] Extract the following and only the following elements from the photo of a receipt:
    - [x] the name of each item
    - [x] its price
- [x] update receipts_tests/expected_results.md tests to yaml format
- [x] update model to PP-OCRv6 Tiny. The hardware target is the crosscall action x3 (Qualcomm SoC 430, dual core cortex-a53 @ 1.4GHz, 3GB RAM 800MHz, 32GB storage, Android 7.1.2, Camera 4000x3000 pixels, 1920x1080 pixels, 24 fps, 3500 mAh battery Li-Polymer)
- [x] after analysing a picture, display the same picture but with the different boxes showing the name of the item in green, and the price in black
- [ ] Add another hardware target: [Motorola e14](https://www.gsmarena.com/motorola_moto_e14-13148.php) (Unisoc T606 Soc, 8 core Cortex A75 & Cortex-A55 @ 1.6 GHz, 2GB RAM, 64GB storage, Android 14, Camera 13Mpx rear 1080p, 30 fps, 5Mpx selfie, 5000mAh, accelerometer & proximity sensors)
- [ ] Make the application to work on real receipt for the crosscall action x3 target (Android 7.1)
