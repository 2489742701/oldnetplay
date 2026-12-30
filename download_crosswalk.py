import urllib.request
import ssl
import os

DOWNLOAD_URLS = [
    "https://github.com/crosswalk-project/crosswalk/releases/download/crosswalk-23.53.589.4/xwalk_core_library-23.53.589.4.aar",
    "https://ghproxy.com/https://github.com/crosswalk-project/crosswalk/releases/download/crosswalk-23.53.589.4/xwalk_core_library-23.53.589.4.aar",
    "https://mirror.ghproxy.com/https://github.com/crosswalk-project/crosswalk/releases/download/crosswalk-23.53.589.4/xwalk_core_library-23.53.589.4.aar",
]

OUTPUT_DIR = r"c:\Users\li\AndroidStudioProjects\Oldnetplay\app\libs"
OUTPUT_FILE = os.path.join(OUTPUT_DIR, "xwalk_core_library-23.53.589.4.aar")

def download_crosswalk():
    if os.path.exists(OUTPUT_FILE):
        print(f"File already exists: {OUTPUT_FILE}")
        return
    
    os.makedirs(OUTPUT_DIR, exist_ok=True)
    
    ssl_context = ssl.create_default_context()
    ssl_context.check_hostname = False
    ssl_context.verify_mode = ssl.CERT_NONE
    
    for url in DOWNLOAD_URLS:
        print(f"\nTrying: {url}")
        try:
            request = urllib.request.Request(url, headers={'User-Agent': 'Mozilla/5.0'})
            
            def progress_hook(count, block_size, total_size):
                if total_size > 0:
                    percent = int(count * block_size * 100 / total_size)
                    downloaded = int(count * block_size / 1024 / 1024)
                    total = int(total_size / 1024 / 1024)
                    print(f"\rProgress: {min(percent, 100)}% ({downloaded}MB / {total}MB)", end="", flush=True)
            
            urllib.request.urlretrieve(url, OUTPUT_FILE, progress_hook)
            print(f"\nDownload completed: {OUTPUT_FILE}")
            print(f"File size: {os.path.getsize(OUTPUT_FILE) / 1024 / 1024:.2f} MB")
            return
            
        except Exception as e:
            print(f"\nFailed: {e}")
            continue
    
    print("\nAll mirrors failed. Please download manually:")
    print("1. Go to: https://github.com/crosswalk-project/crosswalk/releases")
    print("2. Download xwalk_core_library-23.53.589.4.aar")
    print(f"3. Put it in: {OUTPUT_DIR}")

if __name__ == "__main__":
    download_crosswalk()
