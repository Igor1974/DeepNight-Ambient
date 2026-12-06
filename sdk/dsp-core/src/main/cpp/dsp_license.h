#ifndef DSP_LICENSE_H
#define DSP_LICENSE_H

#include <string>

namespace DspCore {

class DspLicenseManager {
public:
    [[maybe_unused]] static std::string getDeviceId();
    [[maybe_unused]] static bool verifyActivationKey(const std::string& key);
    [[maybe_unused]] static bool isProActivated();
    [[maybe_unused]] static bool saveLicenseKey(const std::string& key);
    [[maybe_unused]] static std::string loadSavedLicenseKey();
    [[maybe_unused]] static std::string getLicensePath();

private:
    static std::string calculateKeyHash(const std::string& input);
};

} // namespace DspCore

#endif // DSP_LICENSE_H
