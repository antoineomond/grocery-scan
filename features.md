# OCR
- [x] Extract the total price from the photo of a receipt. For now, assume that the prices printed on the receipt are either in EUR if the receipt is printed in French or in NOK if the receipt is printed in Norwegian.
- [x] Extract the following and only the following elements from the photo of a receipt:
    - [x] the name of each item
    - [x] its price
- [x] update receipts_tests/expected_results.md tests to yaml format
- [x] update model to PP-OCRv6 Tiny. The hardware target is the crosscall action x3 (Qualcomm SoC 430, cortex-a53 @ 1.4GHz, 3GB RAM 800MHz, 32GB storage, Android 7.1.2, Camera 4000x3000 pixels, 1920x1080 pixels, 24 fps, 3500 mAh battery Li-Polymer)
- [ ] after analysing a picture, display the same picture but with the different boxes showing the name of the item in green, and the price in black
