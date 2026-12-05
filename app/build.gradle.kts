    signingConfigs {
        create("release") {
            storeFile = file("release.jks")
            storePassword = "password123"
            keyAlias = "my-key"
            keyPassword = "password123"
            enableV1Signing = true
            enableV2Signing = true
        }
    }
