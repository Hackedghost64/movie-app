from setuptools import find_packages, setup

setup(
    name="screenplay-gateway",
    version="1.2.0",
    description="Screenplay - private streaming gateway: search, stream, download",
    packages=find_packages(include=["moviebox_wrapper", "moviebox_wrapper.*"]),
    include_package_data=True,
    package_data={"moviebox_wrapper": ["protocol_default.yaml", "config_default.yaml"]},
    entry_points={
        "console_scripts": [
            "screenplay-gateway = moviebox_wrapper.cli:main",
        ]
    },
)
