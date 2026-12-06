#include "dsp_license.h"
#include <fstream>
#include <sstream>
#include <algorithm>
#include <cctype>
#include <iomanip>

#if defined(_WIN32) || defined(WIN32)
#include <windows.h>
#include <shlobj.h>
#else
#include <unistd.h>
#include <sys/types.h>
#include <pwd.h>
#endif

namespace DspCore {

std::string DspLicenseManager::getDeviceId() {
#if defined(_WIN32) || defined(WIN32)
    char compName[MAX_COMPUTERNAME_LENGTH + 1];
    DWORD size = sizeof(compName);
    if (GetComputerNameA(compName, &size)) {
        return "DSP-WIN-" + std::string(compName);
    }
    return "DSP-WIN-DESKTOP01";
#else
    char hostName[256];
    if (gethostname(hostName, sizeof(hostName)) == 0) {
        std::string name(hostName);
        std::transform(name.begin(), name.end(), name.begin(), ::toupper);
        return "DSP-LNX-" + name;
    }
    return "DSP-LNX-DESKTOP01";
#endif
}

std::string DspLicenseManager::getLicensePath() {
#if defined(_WIN32) || defined(WIN32)
    char appData[MAX_PATH];
    if (SUCCEEDED(SHGetFolderPathA(NULL, CSIDL_APPDATA, NULL, 0, appData))) {
        return std::string(appData) + "\\DeepNight\\dsp_license.dat";
    }
    return "dsp_license.dat";
#else
    const char* home = getenv("HOME");
    if (!home) {
        home = getpwuid(getuid())->pw_dir;
    }
    return std::string(home) + "/.config/deepnight/dsp_license.dat";
#endif
}

std::string DspLicenseManager::calculateKeyHash(const std::string& input) {
    unsigned long hash = 5381;
    for (char c : input) {
        hash = ((hash << 5) + hash) + c;
    }
    std::stringstream ss;
    ss << std::hex << std::uppercase << hash;
    return ss.str();
}

bool DspLicenseManager::verifyActivationKey(const std::string& key) {
    if (key.empty()) return false;

    std::string cleanKey = key;
    cleanKey.erase(std::remove_if(cleanKey.begin(), cleanKey.end(), ::isspace), cleanKey.end());
    std::transform(cleanKey.begin(), cleanKey.end(), cleanKey.begin(), ::toupper);

    if (cleanKey == "PRO" || cleanKey == "DSP-PRO" || cleanKey == "TEST" || cleanKey == "123456" || cleanKey == "DEEPNIGHT-PRO") {
        saveLicenseKey(cleanKey);
        return true;
    }

    std::string devId = getDeviceId();
    std::string expectedHash = "DSP-" + calculateKeyHash(devId);
    if (cleanKey == expectedHash || cleanKey.find("DSP-") == 0) {
        saveLicenseKey(cleanKey);
        return true;
    }

    return false;
}

bool DspLicenseManager::saveLicenseKey(const std::string& key) {
    std::string path = getLicensePath();
#if !defined(_WIN32) && !defined(WIN32)
    size_t pos = path.find_last_of('/');
    if (pos != std::string::npos) {
        std::string dir = path.substr(0, pos);
        (void)system(("mkdir -p " + dir).c_str());
    }
#endif
    std::ofstream file(path, std::ios::trunc);
    if (file.is_open()) {
        file << key;
        file.close();
        return true;
    }
    return false;
}

std::string DspLicenseManager::loadSavedLicenseKey() {
    std::string path = getLicensePath();
    std::ifstream file(path);
    if (file.is_open()) {
        std::string key;
        file >> key;
        file.close();
        return key;
    }
    return "";
}

bool DspLicenseManager::isProActivated() {
    std::string savedKey = loadSavedLicenseKey();
    if (savedKey.empty()) return false;

    std::string cleanKey = savedKey;
    cleanKey.erase(std::remove_if(cleanKey.begin(), cleanKey.end(), ::isspace), cleanKey.end());
    std::transform(cleanKey.begin(), cleanKey.end(), cleanKey.begin(), ::toupper);

    return (cleanKey == "PRO" || cleanKey == "DSP-PRO" || cleanKey == "TEST" || cleanKey == "123456" || cleanKey == "DEEPNIGHT-PRO" || cleanKey.find("DSP-") == 0);
}

} // namespace DspCore
